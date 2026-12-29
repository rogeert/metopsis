package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.metopsis.core.RunResult.Ending;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Adds tracks to packages with the installed FFmpeg, and reads them back with it. */
@Timeout(120)
class HlsAdditionIntegrationTest {

    private static FFmpeg ffmpeg;

    @TempDir
    private static Path films;

    @TempDir
    private Path results;

    private Path stream;

    @BeforeAll
    static void makeFilms() throws Exception {
        ffmpeg = InstalledFFmpeg.get();
        Files.writeString(films.resolve("italian.srt"), "1\n00:00:02,000 --> 00:00:04,000\nCiao\n");
        Files.writeString(films.resolve("better.srt"), "1\n00:00:02,000 --> 00:00:04,000\nBuongiorno\n");
        InstalledFFmpeg.generate(films, "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=8", "-f", "lavfi", "-i",
                "sine=d=8", "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "flac", "-metadata:s:a", "language=eng",
                "film.mkv");
        InstalledFFmpeg.generate(films, "-f", "lavfi", "-i", "anoisesrc=d=8:a=0.5", "-ac", "2", "italian.wav");
        InstalledFFmpeg.generate(films, "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=8", "-c:v", "libx264",
                "-preset", "ultrafast", "silent.mkv");
    }

    @BeforeEach
    void chooseFolder() {
        stream = results.resolve("the stream");
    }

    private HlsPackage of(String film) throws InterruptedException {
        return HlsPackage.of(ffmpeg.probe(films.resolve(film)), stream).preset(Preset.ULTRAFAST);
    }

    private HlsPackage italianSubtitles(String file) throws InterruptedException {
        MediaInfo info = ffmpeg.probe(films.resolve(file));
        return HlsPackage.of(info, stream).addToExisting().language(info.subtitleStreams().getFirst(), "ita");
    }

    private HlsPackage italianSound() throws InterruptedException {
        MediaInfo info = ffmpeg.probe(films.resolve("italian.wav"));
        return HlsPackage.of(info, stream).addToExisting().language(info.audioStreams().getFirst(), "it");
    }

    private String master() throws IOException {
        return Files.readString(stream.resolve("master.m3u8"));
    }

    /** All files with what is in them. */
    private Map<String, String> everything() throws IOException {
        Map<String, String> all = new TreeMap<>();
        try (Stream<Path> files = Files.walk(stream)) {
            for (Path file : files.toList()) {
                all.put(stream.relativize(file).toString(),
                        Files.isDirectory(file) ? "" : HexFormat.of().formatHex(Files.readAllBytes(file)));
            }
        }
        return all;
    }

    @Test
    void addsSoundAndSubtitles() throws Exception {
        ffmpeg.run(of("film.mkv"));
        Map<String, String> before = everything();

        RunResult result = ffmpeg.run(italianSound());
        ffmpeg.run(italianSubtitles("italian.srt"));

        assertThat(result.ending()).isEqualTo(Ending.COMPLETED);
        Map<String, String> after = everything();
        before.remove("master.m3u8");
        assertThat(after).containsAllEntriesOf(before).doesNotContainKeys("metopsis.added", "metopsis.package",
                "metopsis.lock");
        assertThat(master()).contains(
                "NAME=\"English\",LANGUAGE=\"en\",DEFAULT=YES", "NAME=\"Italian\",LANGUAGE=\"it\",DEFAULT=NO",
                "# media audio/it", "# subtitles subtitles/it", "SUBTITLES=\"subtitles\"");
        assertThat(stream.resolve("subtitles/it/index.m3u8")).content().contains("#EXTINF:8.");
        MediaInfo made = ffmpeg.probe(stream.resolve("master.m3u8"));
        assertThat(made.audioStreams()).hasSize(2);
        assertThat(made.videoStreams()).isNotEmpty();
        assertThat(peak()).isGreaterThan(sizeOf("video/360p") + sizeOf("audio/it"));
    }

    private long peak() throws IOException {
        return master().lines().filter(line -> line.startsWith(HlsTag.VARIANT)).findFirst()
                .map(line -> Long.valueOf(HlsTag.read(HlsTag.VARIANT, line).get("BANDWIDTH").orElseThrow()))
                .orElseThrow();
    }

    /** The average rate. */
    private long sizeOf(String track) throws IOException {
        return HlsTrackFiles.readFinished(stream.resolve(track)).orElseThrow().averageRate() * 99 / 100;
    }

    /** The result is as if the sound had been there from the start. */
    @Test
    void givesASilentFilmItsSound() throws Exception {
        ffmpeg.run(of("silent.mkv"));

        ffmpeg.run(italianSound());

        assertThat(master()).contains("NAME=\"Italian\",LANGUAGE=\"it\",DEFAULT=YES", "mp4a.40.2\"", "AUDIO=\"audio\"");
        assertThat(ffmpeg.probe(stream.resolve("master.m3u8")).audioStreams()).hasSize(1);
        // It is a package like any other.
        ffmpeg.run(of("film.mkv").overwrite());
        assertThat(stream.resolve("audio/it")).doesNotExist();
    }

    @Test
    void replacesATrackOnlyIfAsked() throws Exception {
        ffmpeg.run(of("film.mkv"));
        ffmpeg.run(italianSubtitles("italian.srt"));
        Map<String, String> before = everything();

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.start(italianSubtitles("better.srt")))
                .withMessageContaining("already has a track in \"subtitles/it\"");
        assertThat(everything()).isEqualTo(before);

        ffmpeg.run(italianSubtitles("better.srt").addToExistingOrReplace());
        assertThat(stream.resolve("subtitles/it/subtitles.vtt")).content().contains("Buongiorno");
        Map<String, String> after = everything();
        after.remove("subtitles/it/subtitles.vtt".replace("/", films.getFileSystem().getSeparator()));
        assertThat(before).containsAllEntriesOf(after);
    }

    @Test
    void leavesThePackageAloneIfItCannotAdd() throws Exception {
        assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(() -> ffmpeg.start(italianSound()))
                .withMessageContaining("no finished HLS package");
        assertThat(stream).doesNotExist();
        ffmpeg.run(of("film.mkv"));
        Files.createDirectories(stream.resolve("subtitles/it"));
        Map<String, String> before = everything();

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.start(italianSubtitles("italian.srt")))
                .withMessageContaining("isn't part of the package");
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.start(italianSound().audioFolders("audio/en/more")))
                .withMessageContaining("has a track of its own");
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.start(italianSound().audioFolders("video/360p").addToExistingOrReplace()))
                .withMessageContaining("something of another kind");
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.start(italianSound().segmentFormat(HlsSegmentFormat.MPEG_TS)))
                .withMessageContaining("Call segmentFormat(HlsSegmentFormat.FMP4)");
        try (FFmpegRun _ = ffmpeg.start(italianSoundAsFastAsItPlays())) {
            assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(() -> ffmpeg.start(italianSound()))
                    .withMessageContaining("Another run is writing");
        }
        // A failure of FFmpeg itself, and a run that is stopped.
        Input nothing = Input.of(films.resolve("missing.wav"));
        MediaInfo info = ffmpeg.probe(films.resolve("italian.wav"));
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.run(HlsPackage.of(nothing, info, stream).addToExisting()));
        try (FFmpegRun run = ffmpeg.start(italianSoundAsFastAsItPlays())) {
            Thread.sleep(500);
            run.stop();
            assertThat(run.await().ending()).isIn(Ending.STOPPED, Ending.ABORTED);
        }

        assertThat(everything()).isEqualTo(before);
    }

    private HlsPackage italianSoundAsFastAsItPlays() throws InterruptedException {
        Path film = films.resolve("italian.wav");
        return HlsPackage.of(Input.of(film).option("-re"), ffmpeg.probe(film), stream).addToExisting();
    }

    /** The sound is in its place already when the subtitles can't be moved to theirs. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void undoesEverythingIfOneStepFails(boolean replaces) throws Exception {
        TestSystem.requireOrdinaryUser();
        assumeTrue(Files.getFileStore(films).supportsFileAttributeView(PosixFileAttributeView.class));
        InstalledFFmpeg.generate(films, "-i", "italian.wav", "-i", "italian.srt", "-map", "0", "-map", "1",
                "-metadata:s", "language=ita", "both.mkv");
        ffmpeg.run(of("film.mkv"));
        ffmpeg.run(italianSubtitles("better.srt").subtitleFolders("subtitles/" + (replaces ? "it" : "other")));
        if (replaces) {
            ffmpeg.run(italianSound());
        }
        Map<String, String> before = everything();
        Set<PosixFilePermission> writable = Files.getPosixFilePermissions(stream.resolve("subtitles"));
        Files.setPosixFilePermissions(stream.resolve("subtitles"), PosixFilePermissions.fromString("r-xr-xr-x"));

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.run(of("both.mkv").addToExistingOrReplace()))
                .withMessageContaining("couldn't be added");

        Files.setPosixFilePermissions(stream.resolve("subtitles"), writable);
        assertThat(everything()).isEqualTo(before);
        ffmpeg.run(of("both.mkv").addToExistingOrReplace());
        assertThat(stream.resolve("subtitles/it/subtitles.vtt")).content().contains("Ciao");
    }

    /** Before FFmpeg runs, not after it. */
    @Test
    void keepsForeignFilesInATrackThatIsReplaced() throws Exception {
        ffmpeg.run(of("film.mkv"));
        ffmpeg.run(italianSound());
        Files.writeString(stream.resolve("audio/it/notes.txt"), "mine");

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.start(italianSound().addToExistingOrReplace()))
                .withMessageContaining("notes.txt");
    }

    /** The next run must put the old track back before it does anything else, even if it then fails itself. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void putsATrackBackAfterAProgramThatWasKilledWhileReplacing(boolean newOneWasThere) throws Exception {
        ffmpeg.run(of("film.mkv"));
        ffmpeg.run(italianSound());
        Path track = stream.resolve("audio/it");
        String old = Files.readString(track.resolve("index.m3u8"));
        Path added = Files.createDirectory(stream.resolve(HlsLayout.ADDED));
        Map<String, HlsLayout.Content> known = new LinkedHashMap<>();
        known.put("subtitles/x", HlsLayout.Content.SUBTITLES);
        known.put("audio/it", HlsLayout.Content.MEDIA);
        known.put("metopsis.replaced-2", HlsLayout.Content.MEDIA);
        new HlsRecord(known).write(added);
        Files.createDirectory(added.resolve("audio"));
        Files.move(track, added.resolve("metopsis.replaced-2"));
        Files.writeString(stream.resolve(HlsLayout.UNFINISHED_MASTER), "new");
        if (newOneWasThere) {
            Files.writeString(Files.createDirectory(track).resolve("index.m3u8"), "new");
        }

        assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(() -> ffmpeg.run(italianSound()))
                .withMessageContaining("addToExistingOrReplace()");
        assertThat(track.resolve("index.m3u8")).hasContent(old);
        ffmpeg.run(italianSound().addToExistingOrReplace());
        assertThat(track.resolve("index.m3u8")).exists();
        assertThat(added).doesNotExist();
        assertThat(stream.resolve(HlsLayout.UNFINISHED_MASTER)).doesNotExist();
    }

    /** On Windows, another program can hold a folder at any moment. */
    @Test
    void keepsTheOldTrackIfEvenTheUndoFails() throws Exception {
        ffmpeg.run(of("film.mkv"));
        ffmpeg.run(italianSubtitles("italian.srt"));
        Path track = stream.resolve("subtitles/it");
        String old = Files.readString(track.resolve("subtitles.vtt"));
        HlsPlan plan = italianSubtitles("better.srt").addToExistingOrReplace().plan();
        List<Path> renamed = new ArrayList<>();
        try (HlsAddition addition = HlsAddition.prepare(plan, (from, to) -> {
            if (!renamed.isEmpty()) {
                throw new IOException("in use: " + from);
            }
            renamed.add(from);
            Files.move(from, to);
        })) {
            // In place of FFmpeg.
            Files.writeString(stream.resolve("metopsis.added/subtitles/it/subtitles.vtt"), "WEBVTT\n");

            assertThatExceptionOfType(FFmpegRun.UnfinishedException.class)
                    .isThrownBy(() -> addition.run(Ending.COMPLETED, () -> false))
                    .withMessageContainingAll("is damaged", "metopsis.replaced-1");
        }
        assertThat(track).doesNotExist();
        assertThat(stream.resolve("metopsis.added/metopsis.replaced-1/subtitles.vtt")).hasContent(old);

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.start(italianSubtitles("better.srt")));
        assertThat(track.resolve("subtitles.vtt")).hasContent(old);
        ffmpeg.run(italianSubtitles("better.srt").addToExistingOrReplace());
        assertThat(track.resolve("subtitles.vtt")).content().isNotEqualTo(old);
        assertThat(stream.resolve(HlsLayout.ADDED)).doesNotExist();
    }

    /** Somebody deleted the list. The track must not be deleted too. */
    @Test
    void refusesToGoOnIfNobodyKnowsWhereATrackBelongs() throws Exception {
        ffmpeg.run(of("film.mkv"));
        Path lost = Files.createDirectories(stream.resolve("metopsis.added/metopsis.replaced-1"));
        Files.writeString(stream.resolve(HlsLayout.UNFINISHED_MASTER), "new");

        assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(() -> ffmpeg.start(italianSound()))
                .withMessageContaining("metopsis.replaced-1");
        assertThat(lost).exists();
    }

    @Test
    void replacesTheDefaultSound() throws Exception {
        ffmpeg.run(of("film.mkv"));
        MediaInfo info = ffmpeg.probe(films.resolve("italian.wav"));
        AudioStream better = info.audioStreams().getFirst();
        long before = peak();

        ffmpeg.run(HlsPackage.of(info, stream).addToExistingOrReplace().language(better, "en").title(better, "New mix")
                .audioKbps(320));

        assertThat(master()).contains("NAME=\"New mix\",LANGUAGE=\"en\",DEFAULT=YES", "CHANNELS=\"2\"");
        assertThat(peak()).isGreaterThan(before + 100_000);
        assertThat(ffmpeg.probe(stream.resolve("master.m3u8")).audioStreams())
                .singleElement().satisfies(sound -> assertThat(sound.channels()).isEqualTo(2));
    }

    /** The program was killed while FFmpeg wrote, and later while the tracks moved to their places. */
    @Test
    void goesOnAfterAProgramThatWasKilled() throws Exception {
        ffmpeg.run(of("film.mkv"));
        HlsAddition.prepare(italianSubtitles("italian.srt").plan()).lock().close();
        Files.writeString(stream.resolve("metopsis.added/subtitles/it/subtitles.vtt"), "half");

        ffmpeg.run(italianSubtitles("italian.srt"));

        HlsRecord known = new HlsFolder(stream).readFinished().record();
        known.with(new HlsRecord(Map.of("audio/it", HlsLayout.Content.MEDIA))).write(stream);
        Files.createDirectories(stream.resolve("audio/it"));
        Files.writeString(stream.resolve("audio/it/00000.m4s"), "half");
        ffmpeg.run(italianSound());

        assertThat(master()).contains("# media audio/it", "# subtitles subtitles/it");
        assertThat(ffmpeg.probe(stream.resolve("master.m3u8")).audioStreams()).hasSize(2);
        HlsAddition.prepare(italianSubtitles("italian.srt").addToExistingOrReplace().plan()).lock().close();
        ffmpeg.run(of("silent.mkv").overwrite());
        assertThat(everything().keySet()).doesNotContain("audio", "subtitles", "metopsis.added");
    }

    @Test
    void addsToAPackageWithSoundOnly() throws Exception {
        ffmpeg.run(of("film.mkv").withoutVideo());

        ffmpeg.run(italianSound());

        assertThat(master().lines().filter(line -> line.startsWith("audio/"))).containsExactly("audio/en/index.m3u8");
        assertThat(List.of(master().split("\n"))).filteredOn(line -> line.contains("TYPE=AUDIO")).hasSize(2);
        assertThat(ffmpeg.probe(stream.resolve("master.m3u8")).duration().orElseThrow())
                .isBetween(Duration.ofMillis(7900), Duration.ofMillis(8200));
    }
}
