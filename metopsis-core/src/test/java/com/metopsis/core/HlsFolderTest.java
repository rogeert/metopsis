package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HlsFolderTest {

    private static final MediaInfo FILM = Films.info(Films.video(0, 640, 360), Films.audio(1, 2, Map.of()));

    @TempDir
    private Path around;

    private Path folder;

    @BeforeEach
    void chooseFolder() {
        folder = around.resolve("stream");
    }

    private HlsPackage hls() {
        return HlsPackage.of(around.resolve("film.mkv"), FILM, folder).sizes(HlsSize.P360);
    }

    private static void prepare(HlsPackage hls) throws HlsFolder.UnusableException {
        HlsPlan plan = hls.plan();
        new HlsFolder(plan.folder()).prepare(plan).close();
    }

    private void refuses(HlsPackage hls, String reason) throws IOException {
        List<Path> before = all();
        assertThatExceptionOfType(HlsFolder.UnusableException.class)
                .isThrownBy(() -> prepare(hls))
                .withMessageContaining(reason);
        assertThat(all()).isEqualTo(before);
    }

    private List<Path> all() throws IOException {
        try (Stream<Path> files = Files.walk(around)) {
            return files.sorted().toList();
        }
    }

    /** A package that was made earlier, with other sizes. */
    private void makeOldPackage() throws IOException {
        for (String file : List.of(
                "master.m3u8", "video-1080p/index.m3u8", "video-1080p/init.mp4", "video-1080p/00000.m4s",
                "video-1080p/codec.m3u8", "video-1080p/index.m3u8.tmp", "audio-1/123456.ts",
                "subtitles-2/subtitles.vtt", "subtitles-2/index.m3u8")) {
            make(file);
        }
    }

    private void make(String file) throws IOException {
        Path path = folder.resolve(file);
        Files.createDirectories(path.getParent());
        Files.writeString(path, file);
    }

    @Test
    void makesTheFolders() throws Exception {
        prepare(hls());
        assertThat(folder.resolve("video-360p")).isEmptyDirectory();
        assertThat(folder.resolve("audio-1")).isEmptyDirectory();
    }

    @Test
    void takesAnEmptyFolder() throws Exception {
        Files.createDirectory(folder);
        prepare(hls());
        assertThat(folder.resolve("audio-1")).isEmptyDirectory();
    }

    @Test
    void doesNotMakeTheFolderAround() throws IOException {
        folder = around.resolve("missing").resolve("stream");
        refuses(hls().overwrite(), "missing");
    }

    @Test
    void refusesAFolderWithAnythingInIt() throws IOException {
        make("notes.txt");
        refuses(hls(), "isn't empty");
    }

    @Test
    void refusesAFileInPlaceOfTheFolder() throws IOException {
        Files.writeString(folder, "a file");
        refuses(hls().overwrite(), "is a file");
    }

    @Test
    void replacesAnEarlierPackage() throws Exception {
        makeOldPackage();
        refuses(hls(), "overwrite()");

        prepare(hls().overwrite());

        assertThat(all()).containsExactlyInAnyOrder(
                around, folder, folder.resolve("audio-1"), folder.resolve("video-360p"));
    }

    @Test
    void replacesAPackageThatWasNeverFinished() throws Exception {
        make("video-360p/00000.m4s");
        prepare(hls().overwrite());
        assertThat(folder.resolve("video-360p")).isEmptyDirectory();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "notes.txt", "video-1080p/notes.txt", "video-1080p/deeper/00000.m4s", "audio-1/subtitles.vtt",
        "subtitles-2/00000.m4s", "video-big/00000.m4s", "index.m3u8", "00000.m4s", "video-1080p/0.m4s", "video-9p",
        "video-576p/00000.m4s", "video-1080p/metopsis.lock"
    })
    void deletesNothingIfAnythingElseIsThere(String foreign) throws IOException {
        makeOldPackage();
        make(foreign);
        refuses(hls().overwrite(), "isn't part of an HLS package");
    }

    @Test
    void neverFollowsLinks() throws IOException {
        Path precious = Files.createDirectory(around.resolve("precious"));
        Files.writeString(precious.resolve("00000.m4s"), "keep me");
        makeOldPackage();
        link(folder.resolve("audio-7"), precious);

        refuses(hls().overwrite(), "audio-7");

        assertThat(precious.resolve("00000.m4s")).hasContent("keep me");
    }

    /** On Windows a junction, because everybody may make those. */
    private static void link(Path link, Path target) throws IOException {
        if (System.getProperty("os.name").startsWith("Windows")) {
            Process made = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            assumeTrue(made.onExit().join().exitValue() == 0, "needs junctions");
        } else {
            Files.createSymbolicLink(link, target);
        }
    }

    @Test
    void neverDeletesItsOwnInput() throws IOException {
        makeOldPackage();
        Input inside = Input.of(folder.resolve("audio-1/../video-1080p/index.m3u8"));
        refuses(HlsPackage.of(inside, FILM, folder).overwrite(), "input is inside");
        Input text = Input.of(folder.resolve("video-1080p/index.m3u8").toString());
        refuses(HlsPackage.of(text, FILM, folder).overwrite(), "input is inside");
    }

    /** A package that someone else is writing looks like an earlier one. */
    @Test
    void letsOnlyOneRunIn() throws Exception {
        HlsPlan plan = hls().overwrite().plan();
        try (HlsFolderLock _ = new HlsFolder(folder).prepare(plan)) {
            make("video-360p/00000.m4s");
            refuses(hls().overwrite(), "Another run is writing");
            refuses(hls(), "isn't empty");
            assertThat(folder.resolve("video-360p/00000.m4s")).exists();
        }
        prepare(hls().overwrite());
        assertThat(folder.resolve("video-360p")).isEmptyDirectory();
        assertThat(folder.resolve("metopsis.lock")).doesNotExist();
    }

    /** This process stands for an FFmpeg that goes on after its program was killed. */
    @Test
    void waitsForTheFFmpegOfAProgramThatWasKilled() throws Exception {
        make("metopsis.lock");
        ProcessHandle alive = ProcessHandle.current();
        Path lock = folder.resolve("metopsis.lock");
        Files.writeString(lock, alive.pid() + " " + alive.info().startInstant().orElseThrow());
        refuses(hls().overwrite(), "still writing there: process " + alive.pid());

        Files.writeString(lock, alive.pid() + " 2001-01-01T00:00:00Z");
        prepare(hls().overwrite());
        assertThat(folder.resolve("video-360p")).isEmptyDirectory();
    }

    /** An interrupt closes channels, but may not open the lock or leave it locked for ever. */
    @Test
    void survivesAnInterrupt() throws Exception {
        make("metopsis.lock");
        Files.writeString(folder.resolve("metopsis.lock"), "1 " + "x".repeat(60));
        Thread.currentThread().interrupt();
        try (HlsFolderLock lock = HlsFolderLock.take(folder)) {
            lock.isWrittenBy(ProcessHandle.current());
            assertThatExceptionOfType(HlsFolder.UnusableException.class).isThrownBy(() -> HlsFolderLock.take(folder));
            assertThat(folder.resolve("metopsis.lock"))
                    .hasSize((ProcessHandle.current().pid() + " " + started()).length());
        } finally {
            assertThat(Thread.interrupted()).isTrue();
        }
        assertThat(folder.resolve("metopsis.lock")).doesNotExist();
        HlsFolderLock.take(folder).close();
    }

    private static Instant started() {
        return ProcessHandle.current().info().startInstant().orElseThrow();
    }

    @Test
    void ignoresTheLockOfAProgramThatWasKilled() throws Exception {
        make("metopsis.lock");
        prepare(hls());
        assertThat(folder.resolve("video-360p")).isEmptyDirectory();
    }

    /** So that a package that can only be deleted in part doesn't look usable. */
    @Test
    void deletesTheMasterPlaylistFirst() throws Exception {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"), "only there a file can refuse to be deleted");
        makeOldPackage();
        Path stubborn = folder.resolve("audio-1/123456.ts");
        Files.setAttribute(stubborn, "dos:readonly", true);

        assertThatExceptionOfType(HlsFolder.UnusableException.class).isThrownBy(() -> prepare(hls().overwrite()));

        assertThat(stubborn).exists();
        assertThat(folder.resolve("master.m3u8")).doesNotExist();
        Files.setAttribute(stubborn, "dos:readonly", false);
    }

    @Test
    void acceptsAnAddress() {
        HlsPackage hls = HlsPackage.of(Input.of("https://example.org/film.mp4"), FILM, folder);
        assertThatCode(() -> prepare(hls.overwrite())).doesNotThrowAnyException();
        assertThatExceptionOfType(HlsFolder.UnusableException.class).isThrownBy(() -> prepare(hls));
    }

    @Test
    void deletesAPackageThatWasBegun() throws IOException {
        makeOldPackage();
        make("metopsis.lock");

        new HlsFolder(folder).deletePackage();

        assertThat(all()).containsExactly(around, folder, folder.resolve("metopsis.lock"));
    }

    @Test
    void deletesNothingIfAnythingElseIsInTheFolder() throws IOException {
        makeOldPackage();
        make("video-1080p/notes.txt");
        List<Path> before = all();

        new HlsFolder(folder).deletePackage();

        assertThat(all()).isEqualTo(before);
    }
}
