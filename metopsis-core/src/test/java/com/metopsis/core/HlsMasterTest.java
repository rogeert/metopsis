package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class HlsMasterTest {

    private static final HlsRecord RECORD = new HlsRecord(new LinkedHashMap<>(Map.of(
            "video/720p", HlsLayout.Content.MEDIA)));

    private static final String WITH_VIDEO = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-INDEPENDENT-SEGMENTS
            #EXT-X-STREAM-INF:BANDWIDTH=1000,AVERAGE-BANDWIDTH=800,RESOLUTION=1280x720,CODECS="avc1.64001f"
            video/720p/index.m3u8
            """;

    private static HlsTag track(String type, String name, String folder) {
        return new HlsTag(HlsTag.TRACK).plain("TYPE", type).quoted("GROUP-ID", type.toLowerCase())
                .quoted("NAME", name).plain("DEFAULT", "NO").quoted("URI", folder + "/index.m3u8");
    }

    private static String finished(String text) {
        return text + String.join("\n", RECORD.lines()) + "\n";
    }

    @Test
    void addsTheFirstTracks() {
        HlsMaster master = new HlsMaster(finished(WITH_VIDEO));

        master.requireVersion(7);
        master.add(track("SUBTITLES", "English", "subtitles/en"), "subtitles/en");
        master.add(track("AUDIO", "English", "audio/en"), "audio/en");
        master.add(track("AUDIO", "English", "audio/en-2"), "audio/en-2");
        master.countSound(Set.of("mp4a.40.2"), 130, 120);

        assertThat(master.textWith(RECORD)).isEqualTo(finished("""
                #EXTM3U
                #EXT-X-VERSION:7
                #EXT-X-INDEPENDENT-SEGMENTS
                #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",DEFAULT=YES,URI="audio/en/index.m3u8"
                #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English (2)",DEFAULT=NO,URI="audio/en-2/index.m3u8"
                #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subtitles",NAME="English",DEFAULT=NO,URI="subtitles/en/index.m3u8"
                #EXT-X-STREAM-INF:BANDWIDTH=1130,AVERAGE-BANDWIDTH=920,RESOLUTION=1280x720,\
                CODECS="avc1.64001f,mp4a.40.2",SUBTITLES="subtitles",AUDIO="audio"
                video/720p/index.m3u8
                """));
    }

    /** With names of a group that someone changed by hand, and a line that Metopsis doesn't know. */
    @Test
    void replacesATrackInItsPlace() {
        String before = """
                #EXTM3U
                #EXT-X-VERSION:7
                #EXT-X-SESSION-DATA:DATA-ID="com.example.title",VALUE="A, B"
                #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="mine",NAME="English",DEFAULT=YES,URI="audio/en/index.m3u8"
                #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="mine",NAME="Italian",DEFAULT=NO,URI="audio/it/index.m3u8"
                #EXT-X-STREAM-INF:BANDWIDTH=1000,AVERAGE-BANDWIDTH=800,CODECS="avc1.64001f,mp4a.40.2",AUDIO="mine"
                video/720p/index.m3u8
                """;
        HlsMaster master = new HlsMaster(finished(before));

        assertThat(master.lists("audio/en")).isTrue();
        assertThat(master.lists("audio/de")).isFalse();
        assertThat(master.audioFolders()).containsExactly("audio/en", "audio/it");
        master.add(track("AUDIO", "English", "audio/en"), "audio/en");

        assertThat(master.textWith(RECORD)).isEqualTo(finished(before));
    }

    /** Such as one with another codec, which someone added by hand. */
    @Test
    void leavesVariantsOfOtherGroupsAlone() {
        String before = """
                #EXTM3U
                #EXT-X-STREAM-INF:BANDWIDTH=1000,CODECS="avc1.64001f,mp4a.40.2",AUDIO="aac"
                video/720p/index.m3u8
                #EXT-X-STREAM-INF:BANDWIDTH=2000,CODECS="avc1.64001f,ac-3",AUDIO="ac3"
                video/720p/index.m3u8
                """;
        HlsMaster master = new HlsMaster(before);

        master.add(track("AUDIO", "Italian", "audio/it"), "audio/it");
        master.countSound(Set.of("mp4a.40.2"), 5, 5);

        assertThat(master.isEmpty()).isFalse();
        assertThat(master.textWith(RECORD)).contains("GROUP-ID=\"aac\"", "BANDWIDTH=1005,CODECS",
                "#EXT-X-STREAM-INF:BANDWIDTH=2000,CODECS=\"avc1.64001f,ac-3\",AUDIO=\"ac3\"\n");
        assertThat(new HlsMaster("#EXTM3U").isEmpty()).isTrue();
    }

    /** The address of the first one is only given below. */
    @Test
    void knowsTheTrackOfAPackageWithSoundOnly() {
        String before = """
                #EXTM3U
                #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",DEFAULT=YES
                #EXT-X-STREAM-INF:BANDWIDTH=1000,AVERAGE-BANDWIDTH=800,CODECS="mp4a.40.2",AUDIO="audio"
                audio/en/index.m3u8
                """;
        HlsMaster master = new HlsMaster(finished(before));

        master.add(track("AUDIO", "New", "audio/en"), "audio/en");
        assertThat(master.textWith(RECORD)).isEqualTo(finished(before.replace("\"English", "\"New")));

        master.add(track("AUDIO", "Italian", "audio/it"), "audio/it");
        assertThat(master.audioFolders()).isEqualTo(List.of("audio/it", "audio/en"));
        assertThat(master.textWith(RECORD)).contains("NAME=\"Italian\",DEFAULT=NO,URI=\"audio/it/index.m3u8\"");
    }
}
