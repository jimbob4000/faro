/* Host test for the AirPlay location helpers added by patches 0010 and 0019.
   Build/run with scripts/native-test.sh */
#include <assert.h>
#include <stdio.h>
#include "airplay_location.h"

static void test_location_routing(void) {
    assert(airplay_location_is_direct("https://cdn.example/x/master.m3u8?a=1"));
    assert(airplay_location_is_direct("http://h/v.mp4"));
    assert(!airplay_location_is_direct("mlhls://localhost/master.m3u8"));
    assert(!airplay_location_is_direct(""));
}

static void test_sender_file(void) {
    assert(airplay_location_is_sender_file("vdr://abcd"));
    assert(!airplay_location_is_sender_file("https://cdn.example/v.mp4"));
    assert(!airplay_location_is_sender_file("mlhls://localhost/master.m3u8"));
    assert(!airplay_location_is_sender_file("app://h/index.m3u8?a=1"));
    assert(!airplay_location_is_sender_file("file:///var/v.mp4"));
    assert(!airplay_location_is_sender_file("nonsense"));
    assert(!airplay_location_is_sender_file(""));
}

static void test_url_path_equals(void) {
    assert(airplay_url_path_equals("/master.m3u8?validfrom=1&hash=x", "/master.m3u8"));
    assert(airplay_url_path_equals("/master.m3u8", "/master.m3u8"));
    assert(!airplay_url_path_equals("/master.m3u8x", "/master.m3u8"));
    assert(!airplay_url_path_equals("/media/1.m3u8?x", "/master.m3u8"));
    assert(!airplay_url_path_equals("/master", "/master.m3u8"));
}

int main(void) {
    test_location_routing();
    test_sender_file();
    test_url_path_equals();
    puts("NATIVE OK");
    return 0;
}
