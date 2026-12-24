package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What may be deleted after a failure, without FFmpeg. */
class OutputCleanupTest {

    @TempDir
    private Path folder;

    private Path write(String name) throws IOException {
        return Files.writeString(folder.resolve(name), name);
    }

    private static List<Path> protectedBy(String options) {
        return FFmpegCommand.raw(("-i in.mkv " + options).split(" ")).protectedOutputs();
    }

    @Test
    void deletesWhatWasThereWhenTheOutputsWereOpen() throws IOException {
        Path output = write("film.mp4");
        OutputCleanup cleanup = new OutputCleanup(List.of(output, folder.resolve("never-made.mp4")));

        cleanup.outputsAreOpen();
        cleanup.failed();

        assertThat(output).doesNotExist();
    }

    /** FFmpeg failed before it had opened its outputs, so the file is somebody else's. */
    @Test
    void keepsAFileIfFFmpegNeverReported() throws IOException {
        Path output = write("film.mp4");

        new OutputCleanup(List.of(output)).failed();

        assertThat(output).exists();
    }

    @Test
    void keepsAFileThatCameLater() throws IOException {
        OutputCleanup cleanup = new OutputCleanup(List.of(folder.resolve("film.mp4")));
        cleanup.outputsAreOpen();
        Path output = write("film.mp4");

        cleanup.failed();

        assertThat(output).exists();
    }

    /** Only where the system tells files apart; Windows lets nobody replace an open file. */
    @Test
    void keepsAFileThatReplacedItsOwn() throws IOException {
        Path output = write("film.mp4");
        assumeTrue(Files.readAttributes(output, BasicFileAttributes.class).fileKey() != null, "needs file keys");
        OutputCleanup cleanup = new OutputCleanup(List.of(output));
        cleanup.outputsAreOpen();
        Files.move(write("other"), output, StandardCopyOption.REPLACE_EXISTING);

        cleanup.failed();

        assertThat(output).hasContent("other");
    }

    @Test
    void keepsALinkAndItsTarget() throws IOException {
        Path target = write("target.mp4");
        Path link = folder.resolve("link.mp4");
        try {
            Files.createSymbolicLink(link, target);
        } catch (FileSystemException e) {
            assumeTrue(false, "may not make links: " + e);
        }
        OutputCleanup cleanup = new OutputCleanup(List.of(link));

        cleanup.outputsAreOpen();
        cleanup.failed();

        assertThat(Files.exists(link, LinkOption.NOFOLLOW_LINKS)).isTrue();
        assertThat(target).exists();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "out.mp4", "-c copy out.mkv", "-f mp4 out.xyz", "-f matroska out", "-an out.webm", "-c copy file:out.mp4",
        "out-%d.mp4"})
    void knowsSingleFiles(String options) {
        assertThat(protectedBy(options)).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "p-%d.png", "one.png", "out.vtt", "out.m3u8", "out.mpd", "-f hls out.mp4", "-f segment p-%d.mp4",
        "-f mp4 out.m3u8", "-f tee [f=mp4]out.mp4", "-f null out.mp4", "-f image2 out.mp4",
        "http://example.org/out.mp4", "-f null -"})
    void leavesEverythingElseAlone(String options) {
        assertThat(protectedBy(options)).isEmpty();
    }

    /** The first could be the value of an option that isn't known here. The second has two possible formats. */
    @Test
    void leavesDoubtfulRawOutputsAlone() {
        assertThat(protectedBy("-unknown first.mp4 -c copy second.mp4"))
                .extracting(Path::toString)
                .containsExactly("second.mp4");
        assertThat(protectedBy("-f hls -unknown first.mp4 second.mp4")).isEmpty();
    }
}
