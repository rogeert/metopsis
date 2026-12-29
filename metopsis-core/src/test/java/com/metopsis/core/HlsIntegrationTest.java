package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.within;

import com.metopsis.core.RunResult.Ending;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Makes packages with the installed FFmpeg, and reads them back with it. */
@Timeout(120)
class HlsIntegrationTest {

    private static final String PLACE = "+52.3702+004.8952/";
    private static final double FRAME = 0.04;
    private static final double AAC_BLOCK = 0.025;

    private static FFmpeg ffmpeg;

    @TempDir
    private static Path films;

    @TempDir
    private Path results;

    @BeforeAll
    static void makeFilms() throws Exception {
        TestSystem.requireNamesWithAnyLetters();
        ffmpeg = InstalledFFmpeg.get();
        Files.writeString(films.resolve("en.srt"), """
                1
                00:00:02,000 --> 00:00:04,000
                Hello

                2
                00:00:12,000 --> 00:00:13,000
                Later
                """);
        // A white flash and a beep, both from 3 to 3.2 seconds. FLAC, because AAC would start before the picture.
        InstalledFFmpeg.generate(films,
                "-f", "lavfi", "-i",
                "color=black:s=1280x720:r=25:d=14,drawbox=c=white:t=fill:enable='between(t,3,3.2)'",
                "-f", "lavfi", "-i", "aevalsrc='sin(5529*t)*between(t,3,3.2)':d=14:s=48000",
                "-f", "lavfi", "-i", "sine=d=14", "-i", "en.srt", "-i", "en.srt",
                "-map", "0", "-map", "1", "-map", "2", "-map", "3", "-map", "4",
                "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "flac", "-c:s", "srt",
                "-metadata:s:a:0", "language=eng", "-metadata:s:a:1", "language=ger",
                "-metadata:s:s:0", "language=eng", "-metadata:s:s:1", "language=dut",
                "-metadata", "title=Our secret holiday", "-metadata", "location=" + PLACE, "film.mkv");
        InstalledFFmpeg.generate(films,
                "-f", "lavfi", "-i", "testsrc2=s=640x360:r=30000/1001:d=9", "-c:v", "libx264", "-preset", "ultrafast",
                "silent.mp4");
        InstalledFFmpeg.generate(films,
                "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=14", "-itsoffset", "8", "-f", "lavfi", "-i", "sine=d=6",
                "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "aac", "late-sound.mkv");
        InstalledFFmpeg.generate(films, "-display_rotation", "90", "-i", "silent.mp4", "-c", "copy", "upright.mp4");
    }

    private HlsPackage packageOf(String film) throws InterruptedException {
        Path file = films.resolve(film);
        return HlsPackage.of(ffmpeg.probe(file), in("")).preset(Preset.ULTRAFAST);
    }

    /** In a folder with the signs that people use in names. */
    private Path in(String file) {
        return results.resolve("it's 100% ü 你").resolve(file);
    }

    /** FFmpeg 7 and 8 report the time of the sound that has ended, or of the last subtitle. */
    @ParameterizedTest
    @ValueSource(strings = {"fps=25", "fps=30,select='lt(mod(n,60),30)+not(mod(n,3))'"})
    void tellsHowFarItIsIfOtherTracksAreBehind(String pictures) throws Exception {
        Files.writeString(results.resolve("late.srt"), "1\n00:00:09,000 --> 00:00:10,000\nLate\n");
        InstalledFFmpeg.generate(results, "-f", "lavfi", "-i", "testsrc2=s=320x180:r=30:d=12", "-f", "lavfi", "-i",
                "sine=d=2", "-i", "late.srt", "-map", "0", "-map", "1", "-map", "2", "-vf", pictures, "-fps_mode",
                "vfr", "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "late.mkv");
        List<Progress> updates = new CopyOnWriteArrayList<>();

        ffmpeg.run(HlsPackage.of(ffmpeg.probe(results.resolve("late.mkv")), results.resolve("late")), updates::add);

        assertThat(updates.getLast().time()).isBetween(Duration.ofMillis(11_800), Duration.ofMillis(12_100));
        assertThat(updates.getLast().percent().orElseThrow()).isGreaterThan(98);
    }

    @ParameterizedTest
    @EnumSource
    void makesACompletePackage(HlsSegmentFormat format) throws Exception {
        List<Progress> updates = new CopyOnWriteArrayList<>();
        HlsPackage hls = packageOf("film.mkv").segmentFormat(format);

        RunResult result = ffmpeg.run(hls, updates::add);

        assertThat(result.ending()).isEqualTo(Ending.COMPLETED);
        assertThat(updates).isSortedAccordingTo((a, b) -> a.time().compareTo(b.time()));
        assertThat(updates.getLast().time()).isBetween(Duration.ofMillis(13_900), Duration.ofMillis(14_100));
        assertThat(updates.getLast().percent().orElseThrow()).isGreaterThan(99);
        for (String size : List.of("video/720p", "video/480p", "video/360p")) {
            assertThat(lengths(size)).containsExactly(6, 6, 2);
            assertStartsWithKeyFrames(size);
        }
        for (String track : List.of("audio/en", "audio/de")) {
            assertThat(lengths(track)).hasSize(3).satisfies(lengths -> {
                assertThat(lengths[0]).isCloseTo(6, within(AAC_BLOCK));
                assertThat(lengths[1]).isCloseTo(6, within(AAC_BLOCK));
            });
        }
        assertReadsWithoutError(hls.masterPlaylist());
        MediaInfo info = ffmpeg.probe(hls.masterPlaylist());
        assertThat(info.videoStreams()).extracting(VideoStream::width).containsExactlyInAnyOrder(1280, 854, 640);
        assertThat(info.audioStreams()).extracting(track -> track.language().orElseThrow()).contains("en", "de");
        assertThat(logOf(readingAll(hls.masterPlaylist(), "info")))
                .contains("(en): Subtitle: webvtt", "(nl): Subtitle: webvtt");
        assertThat(everyFile()).noneMatch(name -> name.endsWith("codec.m3u8"));
        assertThat(in("").toFile().list())
                .containsExactlyInAnyOrder("master.m3u8", "video", "audio", "subtitles");
    }

    @ParameterizedTest
    @EnumSource
    void keepsPictureSoundAndSubtitlesInStep(HlsSegmentFormat format) throws Exception {
        ffmpeg.run(packageOf("film.mkv").sizes(HlsSize.P240).segmentFormat(format));

        // Counted from the 10 seconds at which every track starts.
        assertThat(firstMatch("video/240p", "blackdetect=d=0.5", "black_end:([0-9.]+)")).isCloseTo(13, within(FRAME));
        assertThat(firstMatch("audio/en", "silencedetect=n=-20dB:d=0.5", "silence_end: ([0-9.]+)"))
                .isCloseTo(13, within(FRAME));
        assertThat(in("subtitles/en/subtitles.vtt")).hasContent("""
                WEBVTT
                X-TIMESTAMP-MAP=MPEGTS:0,LOCAL:00:00:00.000

                00:12.000 --> 00:14.000
                Hello

                00:22.000 --> 00:23.000
                Later
                """);
    }

    /** FFmpeg reads the start time from both places. Players such as hls.js don't, so this looks at the bytes. */
    @Test
    void hasTheStartTimeInTheSegments() throws Exception {
        ffmpeg.run(packageOf("film.mkv").sizes(HlsSize.P720, HlsSize.P240).preset(Preset.MEDIUM));

        for (String track : List.of("video/720p", "video/240p", "audio/en", "audio/de")) {
            assertStartTimeIsInSegments(track);
            assertThat(startOf(track, "00001.m4s")).as("second segment of " + track).isCloseTo(16, within(AAC_BLOCK));
        }
    }

    /** The package then starts with the sound, so everything else comes later. */
    @Test
    void keepsTracksInStepIfTheSoundStartsFirst() throws Exception {
        Files.writeString(films.resolve("early.srt"), """
                1
                00:00:03,500 --> 00:00:05,000
                Flash
                """);
        InstalledFFmpeg.generate(films,
                "-itsoffset", "0.5", "-f", "lavfi", "-i",
                "color=black:s=320x180:r=25:d=8,drawbox=c=white:t=fill:enable='between(t,3,3.2)'",
                "-f", "lavfi", "-i", "aevalsrc='sin(5529*t)*between(t,3.5,3.7)':d=8:s=48000", "-i", "early.srt",
                "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "flac", "-c:s", "srt", "early-sound.mkv");

        ffmpeg.run(packageOf("early-sound.mkv"));

        double flash = firstMatch("video/360p", "blackdetect=d=0.5", "black_end:([0-9.]+)");
        double beep = firstMatch("audio/und", "silencedetect=n=-20dB:d=0.5", "silence_end: ([0-9.]+)");
        double cue = firstCue("subtitles/und");
        assertThat(cue).isCloseTo(13.5, within(FRAME));
        assertThat(flash).isCloseTo(beep, within(FRAME)).isCloseTo(cue, within(FRAME));
        assertThat(beep).isCloseTo(cue, within(FRAME));
        assertStartTimeIsInSegments("video/360p", "audio/und");
    }

    /** When the first subtitle starts, in seconds. */
    private double firstCue(String track) throws IOException {
        return Pattern.compile("00:(\\d{2}\\.\\d{3}) -->").matcher(Files.readString(in(track + "/subtitles.vtt")))
                .results()
                .mapToDouble(time -> Double.parseDouble(time.group(1)))
                .findFirst().orElseThrow();
    }

    /** With the times that are in the segments. */
    private double firstMatch(String track, String filter, String pattern) throws Exception {
        String type = filter.startsWith("black") ? "-vf" : "-af";
        String log = logOf("-loglevel", "info", "-copyts", "-i", in(track + "/index.m3u8").toString(), type, filter,
                "-f", "null", "-");
        return Pattern.compile(pattern).matcher(log).results()
                .mapToDouble(match -> Double.parseDouble(match.group(1))).findFirst().orElseThrow();
    }

    @Test
    void keepsTagsOfTheFilmToItself() throws Exception {
        ffmpeg.run(packageOf("film.mkv").sizes(HlsSize.P240));

        try (Stream<Path> files = Files.walk(in(""))) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                assertThat(new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1))
                        .as(file.toString()).doesNotContain(PLACE, "secret holiday");
            }
        }
    }

    @Test
    void makesAFilmWithoutSoundWithUnevenFrameRate() throws Exception {
        HlsPackage hls = packageOf("silent.mp4").segmentLength(Duration.ofSeconds(4));
        ffmpeg.run(hls);

        assertThat(lengths("video/360p")).hasSize(3);
        assertThat(lengths("video/360p")[0]).isCloseTo(4, within(FRAME));
        assertReadsWithoutError(hls.masterPlaylist());
        assertThat(hls.masterPlaylist()).content()
                .contains("FRAME-RATE=29.970", "RESOLUTION=640x360").doesNotContain("AUDIO", "mp4a");
        assertThat(in("video/480p")).doesNotExist();
    }

    @Test
    void turnsAnUprightFilm() throws Exception {
        ffmpeg.run(packageOf("upright.mp4"));
        assertThat(ffmpeg.probe(in("video/360p/index.m3u8")).videoStreams().getFirst().height()).isEqualTo(640);
    }

    @Test
    void cutsLateSoundLikeThePicture() throws Exception {
        ffmpeg.run(packageOf("late-sound.mkv"));
        assertThat(lengths("audio/und")).hasSize(3).satisfies(
                lengths -> assertThat(lengths[0]).isCloseTo(6, within(AAC_BLOCK)));
    }

    @Test
    void takesAPartOfAFilm() throws Exception {
        Path film = films.resolve("film.mkv");
        Input part = Input.of(film).startAt(Duration.ofSeconds(5)).duration(Duration.ofSeconds(8));
        ffmpeg.run(HlsPackage.of(part, ffmpeg.probe(film), in("")).sizes(HlsSize.P240).preset(Preset.ULTRAFAST));

        assertThat(lengths("video/240p")).containsExactly(6, 2);
        assertThat(in("subtitles/en/subtitles.vtt")).content().contains("00:17.000 --> ", "Later")
                .doesNotContain("Hello");
        assertStartTimeIsInSegments("video/240p", "audio/en", "audio/de");
    }

    /** With key frames so far apart that FFmpeg finds a cue long before the part. */
    @Test
    void keepsSubtitlesOfAPartInStep() throws Exception {
        Files.writeString(films.resolve("far.srt"), """
                1
                00:00:11,000 --> 00:00:13,000
                Over

                2
                00:00:35,000 --> 00:00:36,000
                Later
                """);
        InstalledFFmpeg.generate(films,
                "-f", "lavfi", "-i", "testsrc2=s=320x180:r=5:d=40", "-i", "far.srt", "-c:v", "libx264", "-g", "1000",
                "-sc_threshold", "0", "-preset", "ultrafast", "-c:s", "srt", "far.mkv");
        Path film = films.resolve("far.mkv");
        ffmpeg.run(HlsPackage.of(Input.of(film).startAt(Duration.ofSeconds(30)), ffmpeg.probe(film), in("")));

        assertThat(in("subtitles/und/subtitles.vtt")).content().contains("00:15.000 --> 00:16.000")
                .doesNotContain("Over");
    }

    @Test
    void leavesOutSoundThatIsOverBeforeThePart() throws Exception {
        InstalledFFmpeg.generate(films,
                "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=10", "-f", "lavfi", "-i", "sine=d=4",
                "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "aac", "short-sound.mkv");
        Path film = films.resolve("short-sound.mkv");
        MediaInfo info = ffmpeg.probe(film);
        HlsPackage late = HlsPackage.of(Input.of(film).startAt(Duration.ofSeconds(6)), info, in("")).overwrite();
        ffmpeg.run(late);

        assertReadsWithoutError(late.masterPlaylist());
        assertThat(late.masterPlaylist()).content().doesNotContain("AUDIO");

        HlsPackage beyond = HlsPackage.of(Input.of(film).startAt(Duration.ofSeconds(60)), info, in("")).overwrite();
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.run(beyond))
                .withMessageContaining("no picture");
        assertThat(beyond.masterPlaylist()).doesNotExist();
    }

    /** As in recordings of a screen, which have times in milliseconds. */
    @Test
    void limitsTheFramesPerSecond() throws Exception {
        InstalledFFmpeg.generate(films, "-f", "lavfi", "-i", "testsrc2=s=320x180:r=1000:d=2", "-c:v", "libx264",
                "-preset", "ultrafast", "fast.mkv");
        ffmpeg.run(packageOf("fast.mkv"));
        assertThat(ffmpeg.probe(in("video/360p/index.m3u8")).videoStreams().getFirst().frameRate()).hasValue(60);
        assertThat(in("master.m3u8")).content().contains("FRAME-RATE=60.000");
    }

    @Test
    void refusesAFolderThatAnotherRunIsWriting() throws Exception {
        Path film = films.resolve("silent.mp4");
        HlsPackage slow = HlsPackage.of(Input.of(film).option("-re"), ffmpeg.probe(film), in("")).overwrite();
        HlsPackage other = packageOf("silent.mp4").overwrite();
        try (FFmpegRun run = ffmpeg.start(slow)) {
            assertThatExceptionOfType(FFmpegFailedException.class)
                    .isThrownBy(() -> ffmpeg.start(other))
                    .withMessageContaining("Another run is writing");
            assertThat(in("metopsis.lock")).isNotEmptyFile();
            run.stop();
            run.await();
        }
        ffmpeg.run(other);
        assertReadsWithoutError(other.masterPlaylist());
        assertThat(in("metopsis.lock")).doesNotExist();
    }

    @Test
    void canBePlayedAfterAnEarlyStop() throws Exception {
        Path film = films.resolve("silent.mp4");
        HlsPackage hls = HlsPackage.of(Input.of(film).option("-re"), ffmpeg.probe(film), in(""))
                .sizes(HlsSize.P360, HlsSize.P240).segmentLength(Duration.ofSeconds(1)).preset(Preset.ULTRAFAST);
        CountDownLatch halfway = new CountDownLatch(1);

        try (FFmpegRun run = ffmpeg.start(hls, progress -> {
            if (progress.time().toSeconds() >= 3) {
                halfway.countDown();
            }
        })) {
            assertThat(halfway.await(60, TimeUnit.SECONDS)).isTrue();
            assertThat(hls.masterPlaylist()).doesNotExist();
            run.stop();
            assertThat(run.await().ending()).isEqualTo(Ending.STOPPED);
        }

        assertReadsWithoutError(hls.masterPlaylist());
        assertThat(in("metopsis.package")).doesNotExist();
        assertThat(Arrays.stream(lengths("video/360p")).sum()).isBetween(3.0, 8.5);
        assertThat(lengths("video/240p")).containsExactly(lengths("video/360p"));
    }

    @Test
    void hasOnlyTheListOfFoldersAfterAFailureOrAKill() throws Exception {
        Path film = films.resolve("film.mkv");
        MediaInfo info = ffmpeg.probe(film);
        HlsPackage broken = HlsPackage.of(Input.of(film).option("-f", "nonsense"), info, in(""));
        assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(() -> ffmpeg.run(broken));
        assertThat(broken.masterPlaylist()).doesNotExist();
        assertThat(in("metopsis.package")).exists();

        HlsPackage killed = HlsPackage.of(Input.of(film).option("-re"), info, in("")).overwrite();
        try (FFmpegRun run = ffmpeg.start(killed)) {
            run.stop(Duration.ZERO);
            run.await();
        }
        assertThat(killed.masterPlaylist()).doesNotExist();
        assertThat(in("metopsis.package")).exists();
    }

    @Test
    void runsExactlyItsArguments() throws Exception {
        HlsPackage hls = packageOf("silent.mp4").sizes(HlsSize.P240);
        try (FFmpegRun run = ffmpeg.start(hls)) {
            run.await();
            List<String> commandLine = run.log().commandLine();
            assertThat(commandLine.subList(1, commandLine.size())).isEqualTo(hls.arguments());
        }
    }

    @Test
    void warnsAboutHdrOnlyAtTheStart() throws Exception {
        Path film = films.resolve("silent.mp4");
        MediaInfo hdr = Films.info(
                Films.video(0, 640, 360, Rotation.NONE,
                Map.of("color_transfer", "smpte2084", "color_space", "ipt-c2")));
        HlsPackage hls = HlsPackage.of(Input.of(film), hdr, in("")).sizes(HlsSize.P240).preset(Preset.ULTRAFAST);

        assertThat(CapturedLog.of(hls::arguments)).isEmpty();
        assertThat(CapturedLog.of(() -> ffmpeg.start(hls).close())).contains("HDR10", "look wrong");
    }

    /** Three audio and three subtitle tracks, two of each in English. */
    private MediaInfo filmWithManyTracks() throws Exception {
        InstalledFFmpeg.generate(films, "-i", "film.mkv", "-map", "0:v", "-map", "0:a:0",
                "-map", "0:a:0", "-map", "0:a:1",
                "-map", "0:s:0", "-map", "0:s:0", "-map", "0:s:1", "-c", "copy", "-t", "3",
                "-metadata:s:a:1", "title=Commentary", "many.mkv");
        return ffmpeg.probe(films.resolve("many.mkv"));
    }

    @Test
    void makesOnlyWhatWasChosen() throws Exception {
        MediaInfo film = filmWithManyTracks();
        HlsPackage hls = HlsPackage.of(film, in("")).sizes(HlsSize.P240).preset(Preset.ULTRAFAST)
                .audioTracks(List.of(film.audioStreams().get(2), film.audioStreams().get(1)))
                .subtitleTracks(List.of(film.subtitleStreams().get(1)))
                .videoFolders("picture/{quality}").audioFolders("{language}/sound").subtitleFolders("{language}/text");

        ffmpeg.run(hls);

        assertThat(foldersWithPlaylists())
                .containsExactlyInAnyOrder("picture/240p", "de/sound", "en/sound-2", "en/text-2");
        assertReadsWithoutError(hls.masterPlaylist());
        MediaInfo made = ffmpeg.probe(hls.masterPlaylist());
        assertThat(made.audioStreams()).hasSize(2);
        assertThat(hls.masterPlaylist()).content().contains(
                "LANGUAGE=\"de\",DEFAULT=YES", "NAME=\"Commentary\",LANGUAGE=\"en\",DEFAULT=NO",
                "URI=\"en/text-2/index.m3u8\"");
    }

    /** Each film has a tone in its center channel only, where voices are. */
    @ParameterizedTest
    @ValueSource(strings = {"3.0", "5.0", "5.1", "5.1(side)", "7.1"})
    void keepsSurroundSound(String layout) throws Exception {
        Path file = results.resolve("surround.mkv");
        InstalledFFmpeg.generate(results, "-f", "lavfi", "-i", "color=black:s=320x180:r=25:d=4", "-f", "lavfi", "-i",
                "sine=d=4:r=48000,pan=" + layout + "|FC=c0", "-c:v", "libx264", "-c:a", "flac", file.toString());

        HlsPackage hls = HlsPackage.of(ffmpeg.probe(file), in("")).maxAudioChannels(HlsAudioChannels.SURROUND_5_1);
        ffmpeg.run(hls);

        AudioStream sound = ffmpeg.probe(in("audio/und/index.m3u8")).audioStreams().getFirst();
        assertThat(sound.channels()).isEqualTo(6);
        assertThat(sound.channelLayout()).contains("5.1");
        assertThat(hls.masterPlaylist()).content().contains("CHANNELS=\"6\"");
        assertThat(loudness("FC")).isGreaterThan(-30);
        assertThat(loudness("BL")).isLessThan(-60);
        assertReadsWithoutError(hls.masterPlaylist());
    }

    /** The mean volume of one channel in decibels. */
    private double loudness(String channel) throws Exception {
        String log = logOf("-i", in("audio/und/index.m3u8").toString(), "-af", "pan=mono|c0=" + channel
                + ",volumedetect", "-f", "null", "-");
        return Double.parseDouble(log.replaceAll("(?s).*mean_volume: (-?[0-9.]+|-inf) dB.*", "$1"));
    }

    @Test
    void makesAPackageWithSoundOnly() throws Exception {
        MediaInfo film = filmWithManyTracks();
        HlsPackage hls = HlsPackage.of(film, in("")).withoutVideo();

        ffmpeg.run(hls);

        assertThat(foldersWithPlaylists()).containsExactlyInAnyOrder(
                "audio/en", "audio/en-2", "audio/de", "subtitles/en", "subtitles/en-2", "subtitles/nl");
        assertReadsWithoutError(hls.masterPlaylist());
        assertThat(ffmpeg.probe(hls.masterPlaylist()).videoStreams()).isEmpty();
        assertThat(in("subtitles/en/index.m3u8")).content().contains("#EXTINF:3.0");
    }

    @Test
    void takesAPartOfTheSound() throws Exception {
        MediaInfo film = ffmpeg.probe(films.resolve("film.mkv"));
        Input part = Input.of(films.resolve("film.mkv")).startAt(Duration.ofSeconds(5)).duration(Duration.ofSeconds(8));
        ffmpeg.run(HlsPackage.of(part, film, in("")).withoutVideo());
        assertThat(in("subtitles/en/subtitles.vtt")).content().contains("00:17.000 --> ", "Later")
                .doesNotContain("Hello");

        Input beyond = Input.of(films.resolve("film.mkv")).startAt(Duration.ofSeconds(60));
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.run(HlsPackage.of(beyond, film, in("")).withoutVideo().overwrite()))
                .withMessageContaining("no sound");
    }

    private List<String> foldersWithPlaylists() throws IOException {
        return everyFile().stream().map(name -> name.replace('\\', '/')).filter(name -> name.endsWith("/index.m3u8"))
                .map(name -> name.substring(0, name.lastIndexOf('/'))).toList();
    }

    @Test
    void keepsAnExistingFolderAndReplacesAPackageOnlyIfAsked() throws Exception {
        HlsPackage hls = packageOf("silent.mp4").sizes(HlsSize.P360);
        ffmpeg.run(hls);
        List<String> before = everyFile();

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.start(hls))
                .withMessageContaining("isn't empty")
                .satisfies(failure -> assertThat(failure.exitCode()).isEmpty());
        assertThat(everyFile()).isEqualTo(before);

        ffmpeg.run(hls.overwrite().sizes(HlsSize.P240));
        assertThat(in("video/240p")).isDirectory();
        assertThat(in("video/360p")).doesNotExist();
    }

    private List<String> everyFile() throws IOException {
        try (Stream<Path> files = Files.walk(in(""))) {
            return files.map(file -> in("").relativize(file).toString()).sorted().toList();
        }
    }

    /** The lengths of the segments, after checking that the playlist is complete and that they all exist. */
    private double[] lengths(String track) throws IOException {
        List<String> lines = Files.readAllLines(in(track + "/index.m3u8"));
        assertThat(lines).startsWith("#EXTM3U").endsWith("#EXT-X-ENDLIST").contains("#EXT-X-PLAYLIST-TYPE:VOD");
        double longest = lines.stream().filter(line -> line.startsWith("#EXT-X-TARGETDURATION:"))
                .mapToDouble(line -> Double.parseDouble(line.substring(line.indexOf(':') + 1))).findFirst()
                .orElseThrow();
        lines.stream().filter(line -> !line.startsWith("#")).forEach(line -> {
            assertThat(line).matches("\\d{5}\\.(m4s|ts)");
            assertThat(in(track).resolve(line)).isNotEmptyFile();
        });
        double[] lengths = lines.stream().filter(line -> line.startsWith("#EXTINF:"))
                .mapToDouble(line -> Double.parseDouble(line.substring(8, line.indexOf(',')))).toArray();
        assertThat(Arrays.stream(lengths).map(Math::rint).max().orElseThrow()).isLessThanOrEqualTo(longest);
        return lengths;
    }

    private void assertStartTimeIsInSegments(String... tracks) throws IOException {
        for (String track : tracks) {
            assertThat(Mp4Times.read(in(track + "/init.mp4")).hasEmptyEdit()).as("empty edit in " + track).isFalse();
            assertThat(startOf(track, "00000.m4s")).as("start of " + track)
                    .isCloseTo(HlsPlan.START.toSeconds(), within(AAC_BLOCK));
        }
    }

    /** In seconds, as it is in the segment. */
    private double startOf(String track, String segment) throws IOException {
        double timescale = Mp4Times.read(in(track + "/init.mp4")).timescale();
        return Mp4Times.read(in(track).resolve(segment)).decodeTime() / timescale;
    }

    private void assertStartsWithKeyFrames(String size) throws Exception {
        String log = logOf("-loglevel", "info", "-skip_frame", "nokey", "-copyts",
                "-i", in(size + "/index.m3u8").toString(), "-vf", "showinfo", "-fps_mode", "passthrough", "-f", "null",
                "-");
        List<Double> times = Pattern.compile("pts_time:([0-9.]+)").matcher(log).results()
                .map(match -> Double.valueOf(match.group(1))).toList();
        assertThat(times).containsExactly(10.0, 16.0, 22.0);
    }

    /** Reads all streams from start to end. */
    private void assertReadsWithoutError(Path playlist) throws Exception {
        assertThat(logOf(readingAll(playlist, "warning"))).isBlank();
    }

    /** FFmpeg 6 and 7 only read subtitles from HLS if they are asked to. Later ones must do it without that. */
    private static String[] readingAll(Path playlist, String logLevel) {
        List<String> arguments = new ArrayList<>();
        if (Version.parse(ffmpeg.version()).filter(version -> version.major() < 8).isPresent()) {
            arguments.addAll(List.of("-strict", "experimental", "-allowed_extensions", "ALL"));
        }
        arguments.addAll(List.of(
                "-loglevel", logLevel, "-i", playlist.toString(), "-map", "0:v?", "-map", "0:a?", "-map", "0:s?",
                "-c:s", "copy", "-f", "null", "-"));
        return arguments.toArray(String[]::new);
    }

    /** What FFmpeg logs, without help from the code under test. */
    private String logOf(String... arguments) throws Exception {
        List<String> commandLine = new ArrayList<>();
        commandLine.add(BinaryFinder.find(System::getenv).ffmpeg().toString());
        commandLine.addAll(List.of("-hide_banner", "-nostats", "-nostdin"));
        commandLine.addAll(List.of(arguments));
        Path log = Files.createTempFile(results, "ffmpeg", ".log");
        Process process = new ProcessBuilder(commandLine).redirectErrorStream(true).redirectOutput(log.toFile())
                .start();
        try {
            assertThat(process.waitFor(Duration.ofSeconds(30))).isTrue();
        } finally {
            process.destroyForcibly();
        }
        String text = Files.readString(log);
        assertThat(process.exitValue()).as(text).isZero();
        return text;
    }
}
