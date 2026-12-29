package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.metopsis.core.HlsTrackFiles.Segment;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HlsPlaylistsTest {

    private static final BooleanSupplier NEVER = () -> false;

    @TempDir
    private Path folder;

    private static final Map<String, HlsTrackFiles> FILES = Map.of(
            "video/1080p", new HlsTrackFiles("avc1.640028",
            List.of(new Segment(6, 3_000_000), new Segment(6, 1_500_000))),
            "video/720p", new HlsTrackFiles("avc1.64001f", List.of(new Segment(6, 750_000), new Segment(6, 750_000))),
            "video/360p", new HlsTrackFiles("avc1.64001e", List.of(new Segment(6, 75_000), new Segment(6, 75_000))),
            "audio/en", new HlsTrackFiles("mp4a.40.2", List.of(new Segment(6, 96_000), new Segment(6, 75_000))),
            "audio/de", new HlsTrackFiles("mp4a.40.2", List.of(new Segment(6, 90_000), new Segment(6, 90_000))));

    @Test
    void listsEverything() {
        HlsPackage hls = HlsPackage.of(
                Input.of(Path.of("film.mkv")),
                Films.info(
                        Films.video(0, 1920, 1080),
                        Films.audio(1, 2, Map.of("language", "eng")),
                        Films.audio(2, 1, Map.of("title", "Kommentar", "language", "ger"), Disposition.DEFAULT),
                        Films.subtitles(3, "subrip"),
                        Films.subtitles(4, "ass", Disposition.FORCED, Disposition.DEFAULT)),
                Path.of("out"))
                .sizes(HlsSize.P1080, HlsSize.P720, HlsSize.P360);

        assertThat(new HlsPlaylists(hls.plan()).master(FILES::get)).isEqualTo("""
                #EXTM3U
                #EXT-X-VERSION:7
                #EXT-X-INDEPENDENT-SEGMENTS
                #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",LANGUAGE="en",DEFAULT=NO,AUTOSELECT=YES,\
                CHANNELS="2",URI="audio/en/index.m3u8"
                #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Kommentar",LANGUAGE="de",DEFAULT=YES,AUTOSELECT=YES,\
                CHANNELS="1",URI="audio/de/index.m3u8"
                #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subtitles",NAME="English",LANGUAGE="en",DEFAULT=NO,\
                AUTOSELECT=YES,FORCED=NO,URI="subtitles/en/index.m3u8"
                #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subtitles",NAME="English (2)",LANGUAGE="en",DEFAULT=NO,\
                AUTOSELECT=YES,FORCED=YES,URI="subtitles/en-2/index.m3u8"
                #EXT-X-STREAM-INF:BANDWIDTH=1128000,AVERAGE-BANDWIDTH=1120000,RESOLUTION=1280x720,FRAME-RATE=25.000,\
                CODECS="avc1.64001f,mp4a.40.2",AUDIO="audio",SUBTITLES="subtitles"
                video/720p/index.m3u8
                #EXT-X-STREAM-INF:BANDWIDTH=4128000,AVERAGE-BANDWIDTH=3120000,RESOLUTION=1920x1080,\
                FRAME-RATE=25.000,CODECS="avc1.640028,mp4a.40.2",AUDIO="audio",SUBTITLES="subtitles"
                video/1080p/index.m3u8
                #EXT-X-STREAM-INF:BANDWIDTH=228000,AVERAGE-BANDWIDTH=220000,RESOLUTION=640x360,FRAME-RATE=25.000,\
                CODECS="avc1.64001e,mp4a.40.2",AUDIO="audio",SUBTITLES="subtitles"
                video/360p/index.m3u8
                # Metopsis HLS package 1, checksum a30cb6a1
                # media video/1080p
                # media video/720p
                # media video/360p
                # media audio/en
                # media audio/de
                # subtitles subtitles/en
                # subtitles subtitles/en-2
                """);
    }

    @Test
    void listsAFilmWithoutSoundAndSubtitles() {
        HlsPackage hls = HlsPackage.of(Input.of(Path.of("a.mp4")), Films.info(Films.video(0, 640, 360)), Path.of("out"))
                .segmentFormat(HlsSegmentFormat.MPEG_TS);

        assertThat(new HlsPlaylists(hls.plan()).master(FILES::get)).isEqualTo("""
                #EXTM3U
                #EXT-X-VERSION:3
                #EXT-X-INDEPENDENT-SEGMENTS
                #EXT-X-STREAM-INF:BANDWIDTH=100000,AVERAGE-BANDWIDTH=100000,RESOLUTION=640x360,FRAME-RATE=25.000,\
                CODECS="avc1.64001e"
                video/360p/index.m3u8
                # Metopsis HLS package 1, checksum e70650bc
                # media video/360p
                """);
    }

    /** Its address is in the variant. With the address in both places, hls.js can't switch to another track. */
    @Test
    void leavesOutTheAddressOfTheSoundThatTheVariantPlays() {
        HlsPackage hls = HlsPackage.of(
                Input.of(Path.of("film.mkv")),
                Films.info(
                        Films.video(0, 1920, 1080), Films.audio(1, 2, Map.of("language", "eng")),
                        Films.audio(2, 1, Map.of("language", "ger"), Disposition.DEFAULT),
                        Films.subtitles(3, "subrip")),
                Path.of("out"))
                .withoutVideo();

        assertThat(new HlsPlaylists(hls.plan()).master(FILES::get)).isEqualTo("""
                #EXTM3U
                #EXT-X-VERSION:7
                #EXT-X-INDEPENDENT-SEGMENTS
                #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",LANGUAGE="en",DEFAULT=NO,AUTOSELECT=YES,\
                CHANNELS="2",URI="audio/en/index.m3u8"
                #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="German",LANGUAGE="de",DEFAULT=YES,AUTOSELECT=YES,\
                CHANNELS="1"
                #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subtitles",NAME="English",LANGUAGE="en",DEFAULT=NO,\
                AUTOSELECT=YES,FORCED=NO,URI="subtitles/en/index.m3u8"
                #EXT-X-STREAM-INF:BANDWIDTH=128000,AVERAGE-BANDWIDTH=120000,CODECS="mp4a.40.2",AUDIO="audio",\
                SUBTITLES="subtitles"
                audio/de/index.m3u8
                # Metopsis HLS package 1, checksum 00da46fe
                # media audio/en
                # media audio/de
                # subtitles subtitles/en
                """);
    }

    @Test
    void givesSubtitlesWithoutVideoTheLengthOfTheLongestSound() throws Exception {
        make("audio/en", ",CODECS=\"mp4a.40.2\"", 4);
        make("audio/de", ",CODECS=\"mp4a.40.2\"", 6);
        Path subtitles = Files.createDirectories(folder.resolve("subtitles/en"));
        Files.writeString(subtitles.resolve("subtitles.vtt"), "WEBVTT\n\n");
        HlsPackage hls = HlsPackage.of(
                Input.of(Path.of("film.mkv")),
                Films.info(
                        Films.audio(1, 2, Map.of("language", "eng")), Films.audio(2, 2, Map.of("language", "ger")),
                        Films.subtitles(3, "subrip")),
                folder).withoutVideo();

        new HlsPlaylists(hls.plan()).write(false, NEVER);

        assertThat(subtitles.resolve("index.m3u8")).content().contains("#EXTINF:6.000000,");
    }

    @Test
    void listsSubtitlesAsOneSegment() {
        assertThat(HlsPlaylists.subtitlePlaylist(20.04)).isEqualTo("""
                #EXTM3U
                #EXT-X-VERSION:3
                #EXT-X-TARGETDURATION:21
                #EXT-X-MEDIA-SEQUENCE:0
                #EXT-X-PLAYLIST-TYPE:VOD
                #EXTINF:20.040000,
                subtitles.vtt
                #EXT-X-ENDLIST
                """);
    }

    @Test
    void ignoresTheRateOfAVeryShortEnd() {
        HlsTrackFiles files = new HlsTrackFiles("x", List.of(new Segment(6, 600_000), new Segment(0.04, 100_000)));
        assertThat(files.peakRate(6)).isEqualTo(800_000);
        assertThat(new HlsTrackFiles("x", List.of(new Segment(1, 1000))).peakRate(6)).isEqualTo(8000);
    }

    @Test
    void tiesSubtitlesToTheSegments() {
        String written = "WEBVTT\n\n00:09.000 --> 00:10.000\nOver\n\n00:09.500 --> 00:11.000\nGoes on\nhere\n\n"
                + "01:00:12.000 --> 01:00:15.000\nLater\n\n";
        assertThat(WebVtt.forSegments(written, Duration.ofSeconds(10))).isEqualTo("""
                WEBVTT
                X-TIMESTAMP-MAP=MPEGTS:0,LOCAL:00:00:00.000

                00:09.500 --> 00:11.000
                Goes on
                here

                01:00:12.000 --> 01:00:15.000
                Later
                """);
        assertThat(WebVtt.forSegments("WEBVTT\n\n", Duration.ofSeconds(10)))
                .isEqualTo("WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:0,LOCAL:00:00:00.000\n");
    }

    /** Times below zero come from cues that begin long before the start of a part. */
    @Test
    void keepsTimesBelowZeroOutOfSubtitles() {
        String written = "WEBVTT\n\n00:-9.-500 --> 00:-7.000\nOver\n\n-1:-2.000 --> 00:-1.000\nOver\n\n"
                + "00:-2.000 --> 00:12.000\nGoes on\n\n00:15.000 --> 00:16.000\n-- Later\n\n";
        assertThat(WebVtt.forSegments(written, Duration.ofSeconds(10))).isEqualTo("""
                WEBVTT
                X-TIMESTAMP-MAP=MPEGTS:0,LOCAL:00:00:00.000

                00:00.000 --> 00:12.000
                Goes on

                00:15.000 --> 00:16.000
                -- Later
                """);
    }

    /** The shortest segments don't count for the highest rate, but do for the average. */
    @Test
    void neverStatesLessThanTheAverageRate() {
        HlsTrackFiles files =
                new HlsTrackFiles("avc1.64001e", List.of(new Segment(6, 600_000), new Segment(2, 1_000_000)));
        assertThat(new HlsPlaylists(silent().plan()).master(name -> files))
                .contains("BANDWIDTH=1600000,AVERAGE-BANDWIDTH=1600000");
    }

    @Test
    void statesAtMost60FramesPerSecond() {
        VideoStream recording = new VideoStream(0, Optional.of("vp9"), 640, 360, Rotation.NONE,
                OptionalDouble.of(1000), Optional.empty(), OptionalLong.empty(), Set.of(), Map.of(), Map.of());
        HlsPackage hls = HlsPackage.of(Input.of(Path.of("a.webm")), Films.info(recording), folder);
        assertThat(new HlsPlaylists(hls.plan()).master(FILES::get)).contains("FRAME-RATE=60.000");
    }

    private HlsPackage silent() {
        return HlsPackage.of(Input.of(Path.of("a.mp4")), Films.info(Films.video(0, 640, 360)), folder);
    }

    private HlsPackage withTwoSounds() {
        return HlsPackage.of(
                Input.of(Path.of("a.mp4")),
                Films.info(
                        Films.video(0, 640, 360), Films.audio(1, 2, Map.of(), Disposition.DEFAULT),
                        Films.audio(2, 2, Map.of())),
                folder);
    }

    /** The smallest part that an MP4 file can have. */
    private static final byte[] BOX = {0, 0, 0, 8, 'm', 'd', 'a', 't'};

    /** What FFmpeg leaves behind for a track. */
    private void make(String track, String codecs, double seconds) throws IOException {
        Path made = Files.createDirectories(folder.resolve(track));
        Files.writeString(made.resolve("codec.m3u8"), "#EXT-X-STREAM-INF:BANDWIDTH=1" + codecs + "\n");
        Files.writeString(made.resolve("index.m3u8"), "#EXTM3U\n#EXTINF:" + seconds + ",\n00000.m4s\n#EXT-X-ENDLIST\n");
        Files.write(made.resolve("init.mp4"), BOX);
        Files.write(made.resolve("00000.m4s"), BOX);
    }

    private Path master() {
        return folder.resolve("master.m3u8");
    }

    @Test
    void writesNothingAfterAStopBeforeTheFirstPieces() throws Exception {
        make("video/360p", ",CODECS=\"avc1.64001e\"", 6);
        new HlsPlaylists(withTwoSounds().plan()).write(true, NEVER);
        assertThat(master()).doesNotExist();
    }

    @Test
    void failsIfFFmpegLeftSomethingOut() throws Exception {
        make("video/360p", ",CODECS=\"avc1.64001e\"", 6);
        assertThatExceptionOfType(IOException.class)
                .isThrownBy(() -> new HlsPlaylists(withTwoSounds().plan()).write(false, NEVER));
        assertThat(master()).doesNotExist();
    }

    @Test
    void leavesOutSoundWithNothingInIt() throws Exception {
        make("video/360p", ",CODECS=\"avc1.64001e\"", 6);
        make("audio/und", "", 0);
        make("audio/und-2", ",CODECS=\"mp4a.40.2\"", 6);

        new HlsPlaylists(withTwoSounds().plan()).write(false, NEVER);

        assertThat(master()).content()
                .contains("NAME=\"Audio 2\",DEFAULT=YES", "avc1.64001e,mp4a.40.2").doesNotContain("audio/und/");
    }

    @Test
    void saysIfThereIsNoPicture() throws Exception {
        make("video/360p", "", 0);
        assertThatExceptionOfType(FFmpegRun.UnfinishedException.class)
                .isThrownBy(() -> new HlsPlaylists(silent().plan()).write(false, NEVER))
                .withMessageContaining("start after its end");
        new HlsPlaylists(silent().plan()).write(true, NEVER);
        assertThat(master()).doesNotExist();
    }

    /** A master playlist that is half written must never have its final name. */
    @Test
    void writesTheMasterPlaylistUnderAnotherNameFirst() throws Exception {
        make("video/360p", ",CODECS=\"avc1.64001e\"", 6);
        Files.createDirectory(folder.resolve("master.m3u8.new"));
        assertThatExceptionOfType(IOException.class)
                .isThrownBy(() -> new HlsPlaylists(silent().plan()).write(false, NEVER));
        assertThat(master()).doesNotExist();
    }

    /** FFmpeg 6.1 says that all is well when the disk is full. */
    @ParameterizedTest
    @CsvSource({"00000.m4s, 0", "00000.m4s, 7", "init.mp4, 0", "codec.m3u8, 0", "index.m3u8, 20"})
    void failsIfAFileIsCutOff(String file, int length) throws Exception {
        make("video/360p", ",CODECS=\"avc1.64001e\"", 6);
        Path cut = folder.resolve("video/360p").resolve(file);
        Files.write(cut, Arrays.copyOf(Files.readAllBytes(cut), length));

        assertThatExceptionOfType(FFmpegRun.UnfinishedException.class)
                .isThrownBy(() -> new HlsPlaylists(silent().plan()).write(false, NEVER))
                .withMessageContaining("\"video/360p/" + file + "\"").withMessageContaining("free space");
        assertThat(master()).doesNotExist();
    }

    @Test
    void failsIfASegmentIsMissing() throws Exception {
        make("video/360p", ",CODECS=\"avc1.64001e\"", 6);
        Files.delete(folder.resolve("video/360p/00000.m4s"));
        assertThatExceptionOfType(FFmpegRun.UnfinishedException.class)
                .isThrownBy(() -> new HlsPlaylists(silent().plan()).write(false, NEVER));
    }

    @ParameterizedTest
    @CsvSource({"376, true", "300, false", "0, false"})
    void looksForWholePacketsInTransportStreams(int length, boolean isComplete) throws Exception {
        make("video/360p", ",CODECS=\"avc1.64001e\"", 6);
        Path track = folder.resolve("video/360p");
        Files.writeString(track.resolve("index.m3u8"), "#EXTM3U\n#EXTINF:6,\n00000.ts\n#EXT-X-ENDLIST\n");
        byte[] segment = new byte[length];
        for (int packet = 0; packet < length; packet += 188) {
            segment[packet] = 0x47;
        }
        Files.write(track.resolve("00000.ts"), segment);

        HlsPlaylists playlists = new HlsPlaylists(silent().segmentFormat(HlsSegmentFormat.MPEG_TS).plan());
        if (isComplete) {
            playlists.write(false, NEVER);
        } else {
            assertThatExceptionOfType(FFmpegRun.UnfinishedException.class)
                    .isThrownBy(() -> playlists.write(false, NEVER));
        }
        assertThat(Files.exists(master())).isEqualTo(isComplete);
    }

    @Test
    void givesUpBetweenSegmentsAndLeavesNothingReadable() throws Exception {
        make("video/360p", ",CODECS=\"avc1.64001e\"", 6);
        HlsPlaylists playlists =
                new HlsPlaylists(silent().encryptedWith(HlsKey.random("https://example.com/key")).plan());
        silent().plan().record().write(folder);
        assertThatExceptionOfType(FFmpegRun.AbandonedException.class)
                .isThrownBy(() -> playlists.write(false, () -> true));
        playlists.deleteIfReadable();
        assertThat(folder).isEmptyDirectory();
    }
}
