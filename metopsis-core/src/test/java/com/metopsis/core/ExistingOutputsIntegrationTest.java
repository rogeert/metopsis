package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Files that exist stay byte for byte the same, whatever FFmpeg itself would do. */
@Timeout(60)
class ExistingOutputsIntegrationTest {

    private static final String HERE = "HERE/";
    private static final String MINE = "mine";
    private static final List<String> FIVE_PICTURES = List.of("-f", "lavfi", "-i", "testsrc2=s=128x96:r=5:d=1");

    private static FFmpeg ffmpeg;

    @TempDir
    private Path folder;

    @BeforeAll
    static void find() {
        ffmpeg = InstalledFFmpeg.get();
    }

    private FFmpegCommand command(String options) {
        List<String> arguments = new ArrayList<>(FIVE_PICTURES);
        Stream.of(options.split(" ")).map(option -> option.replace(HERE, folder + "/")).forEach(arguments::add);
        return FFmpegCommand.raw(arguments.toArray(String[]::new));
    }

    private Map<String, String> files() throws IOException {
        Map<String, String> contents = new TreeMap<>();
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                String name = folder.relativize(file).toString().replace('\\', '/');
                contents.put(name, Files.size(file) == MINE.length() ? Files.readString(file) : "by FFmpeg");
            }
        }
        return contents;
    }

    private void makeAllMine() throws IOException {
        for (String name : files().keySet()) {
            Files.writeString(folder.resolve(name), MINE);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "HERE/one.mkv",
        "HERE/s-%d.png",
        "HERE/s-%03d.png",
        "HERE/s-%3d.jpg",
        "HERE/s%%-%d-%d.png",
        "-c:v png -f image2 HERE/s-%d.xyz",
        "-start_number 7 HERE/s-%d.png",
        "-frame_pts 1 HERE/s-%d.png",
        "-frames:v 1 HERE/s-%d.png",
        "-frames:v 1 HERE/s%%.png",
        "-update 1 HERE/s-%d.png",
        "-an HERE/s-%d.png -c:v mpeg4 HERE/two.mkv",
        "-f mp4 -c:v mpeg4 -an HERE/one.mp4 -r 1 HERE/s-%d.png",
        "-update 1 -frames:v 1 -an HERE/cover.png HERE/s-%d.png",
        "-c:v mpeg2video -an HERE/list.m3u8 -c:v mpeg4 HERE/two.mkv",
        "-c:v png -f IMAGE2 HERE/s-%019d.png",
        "-c:v mpeg4 HERE/v-%d.mkv",
        "-c:v mpeg4 -g 1 -f segment -segment_time 0.4 HERE/part%%-%d.mkv",
        "-c:v mpeg4 -g 1 -f segment -segment_time 0.4 -segment_start_number 3 HERE/part-%02d.mkv",
        "-c:v mpeg2video -g 1 -f ssegment -segment_time 0.4 HERE/part-%d.ts",
        "-c:v mpeg2video -g 1 -f stream_segment,ssegment -segment_time 0.4 HERE/part-%d.ts",
        "-c:v mpeg4 -g 1 -f segment -segment_time 0.4 -segment_list HERE/list.csv HERE/part-%d.mkv",
        "-c:v mpeg2video -g 1 -hls_time 0.4 HERE/list.m3u8",
        "-c:v mpeg2video -g 1 -hls_time 0.4 -hls_segment_filename HERE/own%d.ts HERE/list.m3u8",
        "-c:v mpeg4 -g 1 -seg_duration 0.4 -init_seg_name i.m4s -media_seg_name m$Number$.m4s HERE/film.mpd"
    })
    void refusesToRunTwice(String options) throws IOException, InterruptedException {
        ffmpeg.run(command(options));
        makeAllMine();
        Map<String, String> before = files();

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.run(command(options)))
                .withMessageContaining("already exist")
                .satisfies(failure -> assertThat(failure.exitCode()).isEmpty());

        assertThat(before).isNotEmpty();
        assertThat(files()).isEqualTo(before).allSatisfy((name, content) -> assertThat(content).isEqualTo(MINE));
    }

    /** So one file of the series is enough, whichever it is. */
    @ParameterizedTest
    @ValueSource(strings = {
        "HERE/s-%03d.png",
        "-c:v libwebp HERE/s-%d.webp",
        "HERE/d%d/s.png",
        "-c:v mpeg4 -g 1 -f segment -segment_time 0.2 HERE/part-%d.mkv",
        "-c:v mpeg4 -g 1 -f segment -segment_time 0.2 -segment_start_number 3 -segment_wrap 4 HERE/part-%d.mkv",
        "-c:v mpeg4 -f mp4 -an HERE/one.m3u8 -start_number 9 -r 5 HERE/s-%d.png",
        "-c:v mpeg2video -g 1 -hls_time 0.2 -hls_segment_filename HERE/100%-%%-%d.ts HERE/list.m3u8",
        "-c:v mpeg2video -g 1 -hls_time 0.2 -start_number 3 -hls_segment_filename HERE/own%d.ts HERE/list.m3u8"
    })
    void protectsEverySingleFileThatFFmpegWouldReplace(String options) throws IOException, InterruptedException {
        for (int i = 1; i <= 5; i++) {
            Files.createDirectory(folder.resolve("d" + i));
        }
        ffmpeg.run(command(options));
        List<String> made = files().keySet().stream().filter(name -> !name.endsWith(".m3u8")).toList();
        assertThat(made).hasSizeGreaterThan(1);
        for (String name : made) {
            clear();
            Files.writeString(folder.resolve(name), MINE);

            assertThatExceptionOfType(FFmpegFailedException.class)
                    .isThrownBy(() -> ffmpeg.start(command(options)))
                    .withMessageStartingWith(folder.resolve(name) + " already exists, so nothing was written.");
            assertThat(files()).containsExactlyEntriesOf(Map.of(name, MINE));
        }
    }

    private void clear() throws IOException {
        for (String name : files().keySet()) {
            Files.delete(folder.resolve(name));
        }
    }

    @Test
    void saysHowManyFilesExist() throws IOException {
        Files.writeString(folder.resolve("s-1.png"), MINE);
        Files.writeString(folder.resolve("s-2.png"), MINE);
        String first = folder.resolve("s-1.png") + " already exists, and so ";
        String advice = ". Nothing was written.\nCall overwrite() on the command to replace them,"
                + " or choose another output.";

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.start(command("HERE/s-%d.png")))
                .withMessage(first + "does 1 more file" + advice);

        Files.writeString(folder.resolve("s-9.png"), MINE);
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.start(command("HERE/s-%d.png")))
                .withMessage(first + "do 2 more files" + advice);
    }

    @Test
    void replacesOnlyTheNumbersItMakes() throws IOException, InterruptedException {
        ffmpeg.run(command("HERE/s-%d.png"));
        makeAllMine();

        ffmpeg.run(command("-frames:v 2 HERE/s-%d.png").overwrite());

        assertThat(files()).containsExactly(
                Map.entry("s-1.png", "by FFmpeg"), Map.entry("s-2.png", "by FFmpeg"), Map.entry("s-3.png", MINE),
                Map.entry("s-4.png", MINE), Map.entry("s-5.png", MINE));
    }

    @Test
    void goesOnWithASeries() throws IOException, InterruptedException {
        Files.writeString(folder.resolve("s-001.png"), MINE);
        Files.writeString(folder.resolve("s-002.png"), MINE);

        ffmpeg.run(command("-start_number 3 HERE/s-%03d.png"));

        assertThat(files()).hasSize(7).containsEntry("s-001.png", MINE).containsEntry("s-002.png", MINE);
    }

    static List<String> singleFileEndings() {
        return PossibleOutput.SINGLE_FILE_ENDINGS.stream().sorted().toList();
    }

    /** If this fails, the ending makes a series after all, and existing files of it wouldn't be found. */
    @ParameterizedTest
    @MethodSource("singleFileEndings")
    void makesOneFileForTheseEndings(String ending) throws IOException, InterruptedException {
        String name = "x-%d." + ending;
        // On Windows, FFmpeg finds the folder for the parts of a DASH stream only with this separator.
        String output = folder.resolve(name).toString().replace(File.separatorChar, '/');
        for (String input : List.of("testsrc2=s=128x96:r=25:d=0.2", "sine=r=48000:d=0.2")) {
            try {
                ffmpeg.run(FFmpegCommand.raw("-f", "lavfi", "-i", input, output).overwrite());
            } catch (FFmpegFailedException e) {
                // Not every kind of file can have a picture, or sound.
            }
        }

        assertThat(folder.resolve("x-1." + ending)).doesNotExist();
        assertThat(folder.resolve("x-0." + ending)).doesNotExist();
        assumeTrue(Files.exists(folder.resolve(name)), "This FFmpeg can't write ." + ending);
    }

    @Test
    void doesNotStartIfAFolderCantBeListed() throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"), "needs file modes");
        Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("-wx------"));
        try {
            assumeFalse(Files.isReadable(folder), "root may list everything");
            assertThatExceptionOfType(FFmpegFailedException.class)
                    .isThrownBy(() -> ffmpeg.start(command("HERE/s-%d.png")))
                    .withMessage("Metopsis can't see which files exist in " + folder + ", so nothing was written.\n"
                            + "Allow this program to list the folder, or call overwrite() on the command if files there"
                            + " may be replaced.");
        } finally {
            Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------"));
        }
        assertThat(files()).isEmpty();
    }
}
