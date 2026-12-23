package com.metopsis.cli.protocol;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LocationsTest {

    @ParameterizedTest
    @CsvSource({
        "C:\\Videos\\a b.mkv, a b.mkv",
        "/films/a.mkv, a.mkv",
        "a.mkv, a.mkv",
        "https://example.com/live/one.m3u8?key=1/2, one.m3u8",
        "https://example.com/, example.com",
        "rtsp://admin:secret@192.168.1.5, 192.168.1.5",
        "/, /"
    })
    void namesAFileOrAddress(String location, String name) {
        assertThat(Locations.nameOf(location)).isEqualTo(name);
    }

    @ParameterizedTest
    @CsvSource({
        "https://example.com/file:1, true",
        "RTSP://192.168.1.5, true",
        "file:///films/a.mkv, false",
        "cache:file:///films/a.mkv, false",
        "cache:///films/a.mkv, false",
        "crypto+file:///films/a.mkv, false",
        "'subfile,,start,0,end,0,,:file:///films/a.mkv', false",
        "/films/a.mkv, false"
    })
    void recognisesAddressesInANetwork(String location, boolean isInNetwork) {
        assertThat(Locations.isNetworkAddress(location)).isEqualTo(isInNetwork);
    }
}
