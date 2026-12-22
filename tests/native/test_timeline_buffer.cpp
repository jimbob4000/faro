// Playout buffer on a fake clock. Every frame carries its own number, so lost audio and
// the exact time each frame is heard are visible in the output.
#include "timeline_buffer.h"

#include <cstdlib>
#include <functional>
#include <vector>

int64_t gNowNs = 0;

static constexpr int RATE = 44100, SPF = 352, BURST = 472, OUT_BUF = 1418;
static constexpr int64_t MS = 1000000LL;

#define CHECK(c) do { if (!(c)) { printf("FAIL %s:%d: %s\n", __FILE__, __LINE__, #c); exit(1); } } while (0)

struct Heard { int64_t frame, atNs; };

struct Player {
    TimelineBuffer tb{RATE, 2, 0, 95};
    std::vector<Heard> heard;
    int64_t t0 = 10 * NS_PER_SEC;

    explicit Player(bool scheduled) {
        gNowNs = t0;
        tb.noteOutputBufferFrames(OUT_BUF);
        tb.setScheduled(scheduled);
    }
    int64_t now() const { return gNowNs - t0; }
    static int64_t frameNs(int64_t f) { return f * NS_PER_SEC / RATE; }

    // packet n; frame 0 is due at startNs
    void send(int64_t n, int64_t startNs) {
        int16_t p[SPF * 2];
        for (int i = 0; i < SPF; i++) {
            const int64_t f = n * SPF + i;
            p[2 * i] = (int16_t)(f / 32767 + 1);
            p[2 * i + 1] = (int16_t)(f % 32767);
        }
        tb.write(p, SPF * 2, startNs == 0 ? 0 : t0 + startNs + frameNs(n * SPF));
    }
    void callback() {
        int16_t o[BURST * 2];
        tb.read(o, BURST);
        for (int i = 0; i < BURST; i++)
            if (o[2 * i])
                heard.push_back({(int64_t)(o[2 * i] - 1) * 32767 + o[2 * i + 1],
                                 now() + frameNs(i) + frameNs(OUT_BUF)});
        gNowNs += frameNs(BURST);
    }
    // run until endNs, feeding every packet whose arrival time has come
    void run(int64_t endNs, int64_t startNs, int64_t &next, const std::function<int64_t(int64_t)> &arrival) {
        while (now() < endNs) {
            while (arrival(next) <= now()) send(next++, startNs);
            callback();
        }
    }
    int gaps() const {
        int n = 0;
        for (size_t i = 1; i < heard.size(); i++) n += heard[i].frame != heard[i - 1].frame + 1;
        return n;
    }
};

// first `burstMs` of music at once, then real time
static std::function<int64_t(int64_t)> burstThenLive(int64_t burstMs) {
    return [=](int64_t n) { return std::max<int64_t>(0, Player::frameNs(n * SPF) - burstMs * MS); };
}

static void music_sent_early_plays_complete_and_on_time() {
    for (int64_t leadMs : {150, 250, 1000, 1750}) {
        Player p(true);
        int64_t n = 0;
        p.run(10 * NS_PER_SEC, leadMs * MS, n, burstThenLive(leadMs));
        CHECK(p.heard.front().frame == 0);
        CHECK(p.gaps() == 0);
        CHECK(p.tb.stats().skips == 0 && p.tb.stats().underruns == 0);
        for (const Heard &h : p.heard)
            CHECK(std::llabs(h.atNs - (leadMs * MS + Player::frameNs(h.frame))) < 2 * MS);
    }
}

static void low_delay_mode_still_trims_backlog() {
    Player p(false);
    int64_t n = 0;
    p.run(10 * NS_PER_SEC, 250 * MS, n, burstThenLive(250));
    CHECK(p.tb.stats().skips == 1);
}

static void music_without_clock_sync_or_lead_still_plays_complete() {
    for (int64_t startNs : {(int64_t)0, 1 * MS, -3000 * MS, 60000 * MS}) {
        Player p(true);
        int64_t n = 0;
        p.run(10 * NS_PER_SEC, startNs, n, burstThenLive(0));
        CHECK(p.heard.front().frame == 0);
        CHECK(p.gaps() == 0);
        CHECK((int64_t)p.heard.size() > 9 * RATE);
    }
}

// both dropout tests: 1 s burst + 1 s until the first frame is due = 2 s in reserve
static void dropout_shorter_than_lead_is_not_heard() {
    Player p(true);
    int64_t n = 0;
    p.run(10 * NS_PER_SEC, 1000 * MS, n, [](int64_t i) {
        const int64_t t = std::max<int64_t>(0, Player::frameNs(i * SPF) - 1000 * MS);
        return t > 3000 * MS && t < 3700 * MS ? 3700 * MS : t;
    });
    CHECK(p.gaps() == 0 && p.tb.stats().underruns == 0);
}

static void long_dropout_rejoins_schedule_once() {
    Player p(true);
    int64_t n = 0;
    p.run(12 * NS_PER_SEC, 1000 * MS, n, [](int64_t i) {
        const int64_t t = std::max<int64_t>(0, Player::frameNs(i * SPF) - 1000 * MS);
        return t > 3000 * MS && t < 5600 * MS ? 5600 * MS : t;
    });
    CHECK(p.gaps() == 1);
    CHECK(p.tb.stats().underruns == 1 && p.tb.stats().skips == 1);
    const Heard h = p.heard.back();
    CHECK(std::llabs(h.atNs - (1000 * MS + Player::frameNs(h.frame))) < 15 * MS);
}

static void flush_silences_old_music_and_new_position_is_on_time() {
    Player p(true);
    int64_t n = 0;
    p.run(3 * NS_PER_SEC, 1000 * MS, n, burstThenLive(1000));
    p.tb.flush();
    const size_t before = p.heard.size();
    for (int i = 0; i < 20; i++) p.callback();
    CHECK(p.heard.size() == before);
    // seek: frame 1000 * SPF is due 1 s from now
    const int64_t due = p.now() + 1000 * MS, first = 1000;
    for (int64_t i = first; i < first + 300; i++) p.send(i, due - Player::frameNs(first * SPF));
    for (int i = 0; i < 150; i++) p.callback();
    CHECK(p.heard[before].frame == first * SPF);
    CHECK(std::llabs(p.heard[before].atNs - due) < 2 * MS);
}

int main() {
    music_sent_early_plays_complete_and_on_time();
    low_delay_mode_still_trims_backlog();
    music_without_clock_sync_or_lead_still_plays_complete();
    dropout_shorter_than_lead_is_not_heard();
    long_dropout_rejoins_schedule_once();
    flush_silences_old_music_and_new_position_is_on_time();
    printf("timeline buffer: OK\n");
}
