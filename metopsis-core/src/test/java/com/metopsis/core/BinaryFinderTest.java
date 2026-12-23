package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.metopsis.core.BinaryFinder.Binaries;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.AnnotatedElementContext;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.TempDirFactory;

class BinaryFinderTest {

    private static final String EXTENSION = File.separatorChar == '\\' ? ".exe" : "";
    private static final String FFMPEG = "ffmpeg" + EXTENSION;
    private static final String FFPROBE = "ffprobe" + EXTENSION;

    @TempDir
    private Path root;

    private final Map<String, String> environment = new HashMap<>();

    private Path folder(String name, String... programs) throws IOException {
        Path folder = Files.createDirectories(root.resolve(name));
        for (String program : programs) {
            Path file = Files.createFile(folder.resolve(program));
            file.toFile().setExecutable(true);
        }
        return folder;
    }

    private void path(Object... folders) {
        environment.put(
                "PATH", Stream.of(folders).map(Object::toString).collect(Collectors.joining(File.pathSeparator)));
    }

    private Binaries find() {
        return BinaryFinder.find(environment::get);
    }

    @Test
    void usesTheGivenFolder() throws IOException {
        Path folder = folder("tools", FFMPEG, FFPROBE);

        assertThat(BinaryFinder.in(folder))
                .isEqualTo(new Binaries(folder.resolve(FFMPEG), folder.resolve(FFPROBE)));
    }

    @Test
    void usesTheBinFolderOfTheGivenFolder() throws IOException {
        Path bin = folder("ffmpeg-9.1/bin", FFMPEG, FFPROBE);

        assertThat(BinaryFinder.in(bin.getParent()).ffmpeg()).isEqualTo(bin.resolve(FFMPEG));
    }

    @Test
    void rejectsAFolderWithoutBothPrograms() throws IOException {
        Path folder = folder("half", FFMPEG);

        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(() -> BinaryFinder.in(folder))
                .withMessageContaining(folder.toString())
                .withMessageContaining(FFPROBE);
    }

    @Test
    void prefersTheVariableToThePath() throws IOException {
        Path home = folder("home", FFMPEG, FFPROBE);
        path(folder("other", FFMPEG, FFPROBE));
        environment.put("METOPSIS_FFMPEG_HOME", home.toString());

        assertThat(find().ffprobe()).isEqualTo(home.resolve(FFPROBE));
    }

    @Test
    void doesNotFallBackToThePathWhenTheVariableIsWrong() throws IOException {
        path(folder("other", FFMPEG, FFPROBE));
        environment.put("METOPSIS_FFMPEG_HOME", folder("empty").toString());

        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(this::find)
                .withMessageContaining("METOPSIS_FFMPEG_HOME points to");
        environment.put("METOPSIS_FFMPEG_HOME", "bad\0folder");
        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(this::find)
                .withMessageContaining("not a valid folder");
    }

    @Test
    void takesTheFirstOfEachProgramOnThePath() throws IOException {
        Path first = folder("first", FFMPEG);
        Path second = folder("second", FFMPEG, FFPROBE);
        path("", "bad\0folder", folder("empty"), "\"" + first + "\"", second);

        assertThat(find()).isEqualTo(new Binaries(first.resolve(FFMPEG), second.resolve(FFPROBE)));
    }

    @Test
    void ignoresFoldersNamedLikeTheProgram() throws IOException {
        Files.createDirectories(root.resolve("trap").resolve(FFMPEG));
        path(root.resolve("trap"));

        assertThatExceptionOfType(FFmpegUnavailableException.class).isThrownBy(this::find);
    }

    @Test
    void ignoresRelativeFolders(@TempDir(factory = InBuildFolder.class) Path relative) throws IOException {
        Files.createFile(relative.resolve(FFMPEG)).toFile().setExecutable(true);
        Files.createFile(relative.resolve(FFPROBE)).toFile().setExecutable(true);
        // Absolute, because a system could look up a bare name on the PATH.
        assertThat(BinaryFinder.in(relative).ffmpeg()).isEqualTo(relative.toAbsolutePath().resolve(FFMPEG));
        path(relative);

        assertThatExceptionOfType(FFmpegUnavailableException.class).isThrownBy(this::find);
    }

    /** Makes a temporary folder with a relative path. */
    static final class InBuildFolder implements TempDirFactory {

        @Override
        public Path createTempDirectory(AnnotatedElementContext element, ExtensionContext context) throws IOException {
            return Files.createTempDirectory(Path.of("target"), "relative");
        }
    }

    @Test
    void saysThatRelativeFoldersWereIgnored() {
        path(".", "", "tools");

        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(this::find)
                .withMessageContaining("none of the 0 folders of the PATH.")
                .withMessageContaining("Relative folders in the PATH are ignored: 2.");
    }

    @Test
    void namesOnlyTheFirstFoldersOfALongPath() {
        path(IntStream.range(0, 12).mapToObj(i -> root.resolve("folder" + i)).toArray());

        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(this::find)
                .withMessageContaining("folder9")
                .withMessageNotContaining("folder10")
                .withMessageContaining("and 2 more");
    }

    @Test
    void saysWhereItLookedAndWhatToDo() throws IOException {
        path(folder("a"), folder("b"));

        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(this::find)
                .withMessageContaining("Could not find " + FFMPEG)
                .withMessageContaining("none of the 2 folders of the PATH")
                .withMessageContaining(root.resolve("a").toString())
                .withMessageContaining(root.resolve("b").toString())
                .withMessageContaining("Install FFmpeg")
                .withMessageContaining("METOPSIS_FFMPEG_HOME")
                .withMessageContaining("FFmpeg.in(folder)");
        environment.clear();
        assertThatExceptionOfType(FFmpegUnavailableException.class).isThrownBy(this::find);
    }
}
