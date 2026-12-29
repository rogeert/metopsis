package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.ArrayList;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class HlsFolderTest {

    private static final MediaInfo FILM = Films.info(Films.video(0, 640, 360), Films.audio(1, 2, Map.of()));

    private static final SubtitleStream SUBTITLES = Films.subtitles(2, "subrip");

    @TempDir
    private Path around;

    private Path folder;

    @BeforeEach
    void chooseFolder() {
        folder = around.resolve("stream");
    }

    private HlsPackage hls() {
        return HlsPackage.of(Input.of(around.resolve("film.mkv")), FILM, folder).sizes(HlsSize.P360);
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

    private void make(String file) throws IOException {
        Path path = folder.resolve(file);
        Files.createDirectories(path.getParent());
        Files.writeString(path, file);
    }

    @Test
    void makesTheFolders() throws Exception {
        prepare(hls());
        assertThat(folder.resolve("video/360p")).isEmptyDirectory();
        assertThat(folder.resolve("audio/und")).isEmptyDirectory();
        assertThat(folder.resolve("metopsis.package")).content().contains("# media video/360p", "# media audio/und");
    }

    @Test
    void takesAnEmptyFolder() throws Exception {
        Files.createDirectory(folder);
        prepare(hls());
        assertThat(folder.resolve("audio/und")).isEmptyDirectory();
    }

    /** Folders inside each other can't come from a package, but here they make the second one fail. */
    @Test
    void leavesNothingIfAFolderCannotBeMade() throws Exception {
        HlsPlan plan = hls().plan();
        List<HlsTrack<SubtitleStream>> inTheWay = HlsTrack.of(
                List.of(SUBTITLES), Map.of(SUBTITLES, "audio"), "Subtitles", Optional.empty());
        HlsPlan broken = new HlsPlan(
                plan.input(), folder, plan.settings(), plan.filmLength(), plan.film(), plan.pictures(), plan.audio(), inTheWay);

        assertThatExceptionOfType(HlsFolder.UnusableException.class)
                .isThrownBy(() -> new HlsFolder(folder).prepare(broken));

        assertThat(folder).isEmptyDirectory();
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

    /** Other tools use such names too. */
    @ParameterizedTest
    @ValueSource(strings = {"audio-1/00001.ts", "video/720p/index.m3u8", "big/00000.m4s", "master.m3u8.new"})
    void refusesAFolderThatOnlyLooksLikeAPackage(String file) throws IOException {
        make(file);
        refuses(hls().overwrite(), "isn't part of an HLS package");
        make("master.m3u8");
        refuses(hls().overwrite(), "no list of folders from Metopsis");
    }

    private void assertOnlyTheNewPackage() throws IOException {
        assertThat(all()).containsExactlyInAnyOrder(around, folder, folder.resolve("metopsis.package"),
                folder.resolve("audio"), folder.resolve("audio/und"),
                folder.resolve("video"), folder.resolve("video/360p"));
    }

    private void write(String file, List<String> lines) throws IOException {
        make(file);
        Files.write(folder.resolve(file), lines);
    }

    private static List<String> listOf(String... mediaFolders) {
        Map<String, HlsLayout.Content> folders = new LinkedHashMap<>();
        Stream.of(mediaFolders).forEach(name -> folders.put(name, HlsLayout.Content.MEDIA));
        folders.put("en/text", HlsLayout.Content.SUBTITLES);
        return new HlsRecord(folders).lines();
    }

    /** With folders that somebody chose, two of them inside others. */
    private void makePackage() throws IOException {
        for (String file : List.of("big/index.m3u8", "big/init.mp4", "big/00000.m4s", "big/small/00000.m4s",
                "en/sound/00000.ts", "en/text/subtitles.vtt")) {
            make(file);
        }
    }

    private void makeFinishedPackage() throws IOException {
        makePackage();
        write("master.m3u8", concat(List.of("#EXTM3U", "big/index.m3u8"), listOf("big", "big/small", "en/sound")));
    }

    private static List<String> concat(List<String> first, List<String> second) {
        return Stream.concat(first.stream(), second.stream()).toList();
    }

    @Test
    void replacesAFinishedPackage() throws Exception {
        makeFinishedPackage();
        refuses(hls(), "overwrite()");

        prepare(hls().overwrite());

        assertOnlyTheNewPackage();
    }

    @Test
    void replacesAPackageThatWasCopied() throws Exception {
        makeFinishedPackage();
        String master = Files.readString(folder.resolve("master.m3u8"));
        Files.writeString(folder.resolve("master.m3u8"), "\uFEFF" + master.replace("\n", " \r\n") + "# über");

        prepare(hls().overwrite());

        assertOnlyTheNewPackage();
    }

    /** After a crash between the last two steps of a run. */
    @Test
    void replacesAPackageWithBothLists() throws Exception {
        makeFinishedPackage();
        write("metopsis.package", listOf("big", "big/small", "en/sound"));
        write("metopsis.package.new", List.of("half"));

        prepare(hls().overwrite());

        assertOnlyTheNewPackage();
    }

    /** A run was killed while it added a track. */
    @Test
    void replacesAPackageThatGotMoreTracks() throws Exception {
        makeFinishedPackage();
        write("metopsis.package", listOf("big", "big/small", "en/sound", "more"));
        make("more/00000.ts");

        prepare(hls().overwrite());

        assertOnlyTheNewPackage();
    }

    /** A run was killed, and later another tool used the same folder. */
    @Test
    void keepsAMasterPlaylistThatDoesNotMatchTheListOfItsOwn() throws Exception {
        makeFinishedPackage();
        write("metopsis.package", listOf("big", "big/small", "more"));
        refuses(hls().overwrite(), "doesn't match the list");
        make("master.m3u8");
        refuses(hls().overwrite(), "doesn't match the list");
    }

    static Stream<List<String>> damagedLists() {
        List<String> list = listOf("big", "big/small", "en/sound");
        List<String> renamed = list.stream().map(line -> line.replace("en/", "fr/")).toList();
        return Stream.of(List.of(), List.of("anything"), list.subList(0, 2), list.subList(0, 1), renamed,
                concat(list, List.of("# media more")), concat(list, list), listOf(".."), listOf("../precious"),
                listOf("C:/precious"), listOf("/precious"), List.of("x".repeat(1_000_001)));
    }

    @ParameterizedTest
    @MethodSource("damagedLists")
    void deletesNothingIfTheListIsDamaged(List<String> lines) throws IOException {
        makeFinishedPackage();
        write("metopsis.package", lines);
        refuses(hls().overwrite(), "was changed or is damaged");
    }

    /** With another language that somebody replaced everywhere in the playlist, and a track of their own. */
    @Test
    void keepsATrackThatWasPutInByHand() throws IOException {
        makeFinishedPackage();
        make("fr/sound/00000.ts");
        Path master = folder.resolve("master.m3u8");
        Files.writeString(master, Files.readString(master).replace("en/", "fr/"));

        refuses(hls().overwrite(), "was changed or is damaged");
    }

    @Test
    void keepsAForeignMasterPlaylist() throws IOException {
        make("master.m3u8");
        refuses(hls().overwrite(), "no list of folders from Metopsis");
        make("video/720p/index.m3u8");
        refuses(hls().overwrite(), "no list of folders from Metopsis");
    }

    @ParameterizedTest
    @ValueSource(strings = {"notes.txt", "big/notes.txt", "other/00000.m4s", "en/00000.m4s", "big/small/more/00000.m4s",
        "en/text/00000.m4s", "en/sound/subtitles.vtt", "video-360p/00000.m4s", "index.m3u8", "00000.m4s", "big/0.m4s",
        "big/metopsis.lock"})
    void deletesNothingThatTheListDoesNotName(String foreign) throws IOException {
        makeFinishedPackage();
        make(foreign);
        refuses(hls().overwrite(), "isn't part of an HLS package");
    }

    @Test
    void neverFollowsALinkAboveATrack() throws IOException {
        Path precious = Files.createDirectories(around.resolve("precious/small"));
        Files.writeString(precious.resolve("00000.m4s"), "keep me");
        make("en/text/subtitles.vtt");
        write("master.m3u8", listOf("big/small"));
        link(folder.resolve("big"), precious.getParent());

        refuses(hls().overwrite(), "isn't part of an HLS package");

        assertThat(precious.resolve("00000.m4s")).hasContent("keep me");
    }

    @ParameterizedTest
    @ValueSource(strings = {"metopsis.package", "master.m3u8"})
    void neverReadsAListThatIsALink(String file) throws IOException {
        makePackage();
        link(folder.resolve(file), Files.createDirectory(around.resolve("elsewhere")));
        refuses(hls().overwrite(), file);
    }

    /** Whatever can't be deleted, the next try still knows what belongs to the package. */
    @Test
    void canGoOnAfterADeletionThatStoppedAnywhere() throws Exception {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"), "only there a file can refuse to be deleted");
        for (int i = 0; i < 7; i++) {
            folder = around.resolve("stream" + i);
            makeFinishedPackage();
            Path stubborn = filesIn(folder).get(i);
            Files.setAttribute(stubborn, "dos:readonly", true);

            assertThatExceptionOfType(HlsFolder.UnusableException.class).isThrownBy(() -> prepare(hls().overwrite()));

            assertThat(folder.resolve("metopsis.package")).exists();
            assertThat(folder.resolve("master.m3u8")).satisfiesAnyOf(
                    master -> assertThat(master).doesNotExist(), master -> assertThat(master).isEqualTo(stubborn));
            Files.setAttribute(stubborn, "dos:readonly", false);
            prepare(hls().overwrite());
            assertThat(filesIn(folder)).containsExactly(folder.resolve("metopsis.package"));
        }
    }

    private static List<Path> filesIn(Path folder) throws IOException {
        try (Stream<Path> files = Files.walk(folder)) {
            return files.filter(Files::isRegularFile).sorted().toList();
        }
    }

    @Test
    void takesAFolderWhoseListWasOnlyBegun() throws Exception {
        write("metopsis.package.new", List.of("half"));
        prepare(hls().overwrite());
        assertOnlyTheNewPackage();
    }

    @Test
    void replacesAPackageThatWasNeverFinished() throws Exception {
        prepare(hls());
        make("video/360p/00000.m4s");
        prepare(hls().overwrite());
        assertThat(folder.resolve("video/360p")).isEmptyDirectory();
    }

    @Test
    void neverFollowsLinks() throws IOException {
        Path precious = Files.createDirectory(around.resolve("precious"));
        Files.writeString(precious.resolve("00000.m4s"), "keep me");
        write("master.m3u8", listOf("big"));
        link(folder.resolve("big"), precious);

        refuses(hls().overwrite(), "\"big\"");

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
        makeFinishedPackage();
        Input inside = Input.of(folder.resolve("en/../big/index.m3u8"));
        refuses(HlsPackage.of(inside, FILM, folder).overwrite(), "input is inside");
        Input text = Input.of(folder.resolve("big/index.m3u8").toString());
        refuses(HlsPackage.of(text, FILM, folder).overwrite(), "input is inside");
    }

    /** A package that someone else is writing looks like an earlier one. */
    @Test
    void letsOnlyOneRunIn() throws Exception {
        HlsPlan plan = hls().overwrite().plan();
        try (HlsFolderLock _ = new HlsFolder(folder).prepare(plan)) {
            make("video/360p/00000.m4s");
            refuses(hls().overwrite(), "Another run is writing");
            refuses(hls(), "isn't empty");
            assertThat(folder.resolve("video/360p/00000.m4s")).exists();
        }
        prepare(hls().overwrite());
        assertThat(folder.resolve("video/360p")).isEmptyDirectory();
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
        assertThat(folder.resolve("video/360p")).isEmptyDirectory();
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

    /** One that is refused must not open the file: on Linux and macOS, closing it would free the lock for others. */
    @Test
    void keepsTheLockAfterRefusingAnotherRun() throws Exception {
        make("metopsis.lock");
        try (HlsFolderLock _ = HlsFolderLock.take(folder)) {
            assertThatExceptionOfType(HlsFolder.UnusableException.class).isThrownBy(() -> HlsFolderLock.take(folder));
            assertThat(lockElsewhere()).contains(LockingHost.REFUSED);
        }
        assertThat(lockElsewhere()).contains(LockingHost.LOCKED);
    }

    private String lockElsewhere() throws Exception {
        List<String> command = new ArrayList<>(FakeTool.java(LockingHost.class, List.of()));
        command.add(folder.toString());
        Process host = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        return new String(host.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    @Test
    void neverGivesTheLockToTwoRuns() throws Exception {
        make("metopsis.lock");
        AtomicInteger holders = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        try (ExecutorService runs = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int run = 0; run < 4; run++) {
                runs.submit(() -> {
                    for (int i = 0; i < 2_000; i++) {
                        try (HlsFolderLock _ = HlsFolderLock.take(folder)) {
                            most.accumulateAndGet(holders.incrementAndGet(), Math::max);
                            holders.decrementAndGet();
                        } catch (HlsFolder.UnusableException e) {
                            Thread.onSpinWait();
                        }
                    }
                    return null;
                });
            }
        }
        assertThat(most).hasValue(1);
    }

    private static Instant started() {
        return ProcessHandle.current().info().startInstant().orElseThrow();
    }

    @Test
    void ignoresTheLockOfAProgramThatWasKilled() throws Exception {
        make("metopsis.lock");
        prepare(hls());
        assertThat(folder.resolve("video/360p")).isEmptyDirectory();
    }

    /** So that a package that can only be deleted in part doesn't look usable. */
    @Test
    void deletesTheMasterPlaylistFirst() throws Exception {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"), "only there a file can refuse to be deleted");
        makeFinishedPackage();
        Path stubborn = folder.resolve("en/sound/00000.ts");
        Files.setAttribute(stubborn, "dos:readonly", true);

        assertThatExceptionOfType(HlsFolder.UnusableException.class).isThrownBy(() -> prepare(hls().overwrite()));

        assertThat(stubborn).exists();
        assertThat(folder.resolve("master.m3u8")).doesNotExist();
        Files.setAttribute(stubborn, "dos:readonly", false);
    }

    /** FFmpeg was content, but there is nothing to play, or the playlists can't be written. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void leavesNothingIfTheLastStepFails(boolean hasFiles) throws Exception {
        HlsPlan plan = hls().plan();
        HlsFolder own = new HlsFolder(folder);
        try (HlsNewPackage end = new HlsNewPackage(new HlsPlaylists(plan), own.prepare(plan), Optional.of(own))) {
            if (hasFiles) {
                for (String track : List.of("video/360p", "audio/und")) {
                    make(track + "/index.m3u8");
                    make(track + "/codec.m3u8");
                    Files.writeString(folder.resolve(track + "/index.m3u8"), "#EXTM3U\n#EXT-X-ENDLIST\n");
                    Files.writeString(folder.resolve(track + "/codec.m3u8"), "#EXTM3U\n");
                }
            }

            assertThatExceptionOfType(FFmpegRun.UnfinishedException.class)
                    .isThrownBy(() -> end.run(RunResult.Ending.COMPLETED, () -> false))
                    .withMessageContaining(hasFiles ? "no picture" : "couldn't be written");
        }
        assertThat(folder).isEmptyDirectory();
    }

    @Test
    void acceptsAnAddress() {
        HlsPackage hls = HlsPackage.of(Input.of("https://example.org/film.mp4"), FILM, folder);
        assertThatCode(() -> prepare(hls.overwrite())).doesNotThrowAnyException();
        assertThatExceptionOfType(HlsFolder.UnusableException.class).isThrownBy(() -> prepare(hls));
    }

    @Test
    void deletesAPackageThatWasBegun() throws IOException {
        makeFinishedPackage();
        make("metopsis.lock");

        new HlsFolder(folder).deletePackage();

        assertThat(all()).containsExactly(around, folder, folder.resolve("metopsis.lock"));
    }

    @Test
    void deletesNothingIfAnythingElseIsInTheFolder() throws IOException {
        makeFinishedPackage();
        make("big/notes.txt");
        List<Path> before = all();

        new HlsFolder(folder).deletePackage();

        assertThat(all()).isEqualTo(before);
    }
}
