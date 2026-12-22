#ifndef AUDIO_TIME_H
#define AUDIO_TIME_H

#include <cstdint>

static constexpr int64_t NS_PER_SEC = 1000000000LL;

// set by the test
extern int64_t gNowNs;
static inline int64_t monoNs() { return gNowNs; }

#endif  // AUDIO_TIME_H
