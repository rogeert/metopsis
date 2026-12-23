package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Runs no FFmpeg. {@link ExistingOutputsIntegrationTest} checks that FFmpeg reads the names in the same way. */
class ExistingOutputsTest {

    private static final String HERE = "HERE/";

    @TempDir
    private Path folder;

    private void make(String... names) throws IOException {
        for (String name : names) {
            Files.createDirectories(folder.resolve(name).getParent());
            Files.writeString(folder.resolve(name), "mine");
        }
    }

    /** What exists of the outputs. {@code HERE/} stands for the folder of the test. */
    private List<String> existing(String... arguments) {
        return namesOf(FFmpegCommand.raw(Stream.of(arguments)
                .map(argument -> argument.replace(HERE, folder + "/"))
                .toArray(String[]::new)));
    }

    private List<String> namesOf(FFmpegCommand command) {
        return command.existingOutputs().stream()
                .map(file -> folder.relativize(file).toString().replace('\\', '/'))
                .toList();
    }

    @ParameterizedTest
    @CsvSource({
        // The name, a file that counts, and one that doesn't.
        "s-%d.png,        s-1.png,        s-01.png",
        "s-%d.png,        s-4711.png,     s-0.png",
        "s-%d.png,        s-1.png,        s-1.jpg",
        "s-%d.png,        s-1.png,        s-1b.png",
        "s-%d.png,        s-1.png,        s-%d.png",
        "s-%03d.png,      s-001.png,      s-1.png",
        "s-%03d.png,      s-1000.png,     s-0001.png",
        "s-%3d.png,       s-001.png,      s-1.png",
        "s-%d-%02d.png,   s-3-03.png,     s-3-04.png",
        "s%%-%d.png,      s%-1.png,       s%%-1.png",
        "s%5%-%d.png,     s%-1.png,       s-1.png",
        "%d.png,          1.png,          x1.png",
        "2024%03d.png,    2024001.png,    2024.png",
        "%d5.png,         15.png,         5.png",
        "%d5.png,         155.png,        151.png",
        "s-%d.webp,       s-1.webp,       s-1.png",
        "s-%d.unknown,    s-1.unknown,    s-1.png",
        "d%d/s.png,       d2/s.png,       d2/t.png",
        "d%d/s-%d.png,    d2/s-2.png,     d2/s-1.png",
        "100%%/s-%d.png,  100%/s-1.png,   100%%/s-1.png",
        "s-9999999999999999999-%d.png, s-9999999999999999999-1.png, s-1.png",
        "s-%020d.png,     s-00000000000000000001.png, s-0000000000000000001.png",
        "s-%0000000000001d.png, s-1.png,  s-01.png",
        "s-%d.png,        s-1.png,        s-99999999999999999999999.png"
    })
    void findsTheFilesOfASeries(String name, String counts, String doesnt) throws IOException {
        make(counts, doesnt);

        assertThat(existing("-i", "a.mkv", HERE + name)).containsExactly(counts);
    }

    @Test
    void sortsASeriesByNumber() throws IOException {
        make("s-10.png", "s-9.png", "s-1.png");

        assertThat(existing("-i", "a.mkv", HERE + "s-%d.png")).containsExactly("s-1.png", "s-9.png", "s-10.png");
    }

    @Test
    void leavesItToTheFileSystemWhetherCapitalLettersMatter() throws IOException {
        make("S-007.PNG");
        boolean areSame = Files.exists(folder.resolve("s-007.png"));

        assertThat(existing("-i", "a.mkv", HERE + "s-%03d.png")).hasSize(areSame ? 1 : 0);
    }

    @Test
    void readsARelativeName() {
        assertThat(FFmpegCommand.raw("-i", "a.mkv", "pom.xml").existingOutputs()).containsExactly(Path.of("pom.xml"));
        assertThat(FFmpegCommand.raw("-i", "a.mkv", "po%d.xml").existingOutputs()).isEmpty();
        assertThat(FFmpegCommand.raw("-i", "a.mkv", "sr%d/a.xml").existingOutputs()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "-start_number 5,                        5",
        "-start_number 6,                        6",
        "-start_number 0,                        0",
        "-start_number 0x5,                      0",
        "-frame_pts 1,                           0",
        "-frame_pts 0,                           1",
        "-f image2,                              1",
        "-f IMAGE2,                              1",
        "-f segment -segment_start_number 5 -segment_wrap 3, 0",
        "'-f stream_segment,ssegment',           0",
        "-f segment,                             0",
        "-f ssegment,                            0",
        "-f stream_segment,                      0",
        "-f segment -segment_start_number 5,     5",
        "-f segment -start_number 5,             0"
    })
    void countsFromTheFirstNumber(String options, int first) throws IOException {
        make("s-0.png", "s-1.png", "s-2.png", "s-3.png", "s-4.png", "s-5.png", "s-6.png");

        assertThat(existing(Stream.concat(Stream.concat(Stream.of("-i", "a.mkv"), Stream.of(options.split(" +"))),
                Stream.of(HERE + "s-%d.png")).toArray(String[]::new)))
                .hasSize(7 - first)
                .first().isEqualTo("s-" + first + ".png");
    }

    @Test
    void findsEveryOutputOfACommand() throws IOException {
        make("a.mkv", "s-1.png", "t-1.png", "z.mp4");

        assertThat(existing(
                "-i", HERE + "in.mkv", "-c", "copy", HERE + "a.mkv", "-an", HERE + "s-%d.png", "-map", "-0:a",
                HERE + "t-%d.png", HERE + "z.mp4"))
                .containsExactly("a.mkv", "s-1.png", "t-1.png", "z.mp4");
    }

    @Test
    void usesOnlyTheOptionsOfTheOutput() throws IOException {
        make("s-1.png", "s-5.png");

        assertThat(existing("-start_number", "5", "-i", HERE + "in-%d.png", HERE + "s-%d.png")).hasSize(2);
        assertThat(existing("-i", "a.mkv", "-start_number", "5", HERE + "a.mkv", HERE + "s-%d.png")).hasSize(2);
    }

    /** Known here or not, such an option has no value, so the file after it is an output with options of its own. */
    @ParameterizedTest
    @CsvSource({
        "-f mp4 -an one.mp4 -r 1 s-%d.png",
        "-f mp4 -an one -r 1 s-%d.png",
        "-f mp4 -new_switch one.mp4 -r 1 s-%d.png",
        "-frames:v 1 -update 1 -an cover.png -r 5 s-%d.png",
        "-update 1 -new_switch cover.png -r 5 s-%d.png",
        "-start_number 100 -new_switch a-%d.png s-%d.png",
        "-strftime 1 -shortest x.png s-%d.png",
        "-f 3gp -autoscale:v film.3gp -r 5 s-%d.png",
        "-f 3gp -new_switch film.3gp -r 5 s-%d.png",
        "-f mp4 -noautoscale film -r 5 s-%d.png",
        "-strftime 1 -new_switch x.png -new_switch y.png s-%d.png"
    })
    void keepsTheOptionsOfTwoOutputsApart(String arguments) throws IOException {
        make("s-1.png");

        assertThat(existing(Stream.concat(Stream.of("-i", "a.mkv"), Stream.of(arguments.split(" "))
                .map(argument -> argument.startsWith("s-") ? HERE + argument : argument)).toArray(String[]::new)))
                .containsExactly("s-1.png");
    }

    @Test
    void keepsTheOptionsOfTypedOutputsApart() throws IOException {
        make("s-1.png", "l.m3u8", "s-100.png");
        Input input = Input.of(folder.resolve("in.mkv"));
        Output series = Output.of(folder.resolve("s-%d.png"));

        assertThat(namesOf(FFmpegCommand.of(
                input, Output.of(folder.resolve("film.mp4")).container(Container.MP4).option("-an"), series)))
                .containsExactly("s-1.png", "s-100.png");
        assertThat(namesOf(FFmpegCommand.of(
                input, Output.of(folder.resolve("l.m3u8")).option("-an"), series.option("-start_number", "50"))))
                .containsExactly("l.m3u8", "s-100.png");
    }

    @Test
    void findsWhatFFmpegWouldReplaceAfterAnUnknownOption() throws IOException {
        make("l.m3u8", "m.mpd", "s-%d.png", "film.mkv");

        for (String option : List.of("-an", "-new_switch")) {
            assertThat(existing("-i", "a.mkv", option, HERE + "l.m3u8", "b.mkv")).containsExactly("l.m3u8");
            assertThat(existing("-i", "a.mkv", option, HERE + "m.mpd", "b.mkv")).containsExactly("m.mpd");
            assertThat(existing("-i", "a.mkv", "-update", "1", option, HERE + "s-%d.png", "b.mkv"))
                    .containsExactly("s-%d.png");
        }
        assertThat(existing("-i", "a.mkv", "-f", "hls", "-new_switch", HERE + "film.mkv", "b.mkv"))
                .containsExactly("film.mkv");
        assertThat(existing("-i", "a.mkv", "-an", HERE + "film.mkv", "b.mkv")).containsExactly("film.mkv");
    }

    @Test
    void worksForTypedOutputs() throws IOException {
        make("s-1.png", "film.mkv", "v-1.mkv");
        Input input = Input.of(folder.resolve("in.mkv"));

        assertThat(namesOf(FFmpegCommand.of(
                input, Output.of(folder.resolve("s-%d.png")), Output.of(folder.resolve("film.mkv")),
                Output.of(folder.resolve("v-%d.mkv")))))
                .containsExactly("s-1.png", "film.mkv");
        assertThat(namesOf(FFmpegCommand.of(input, Output.of(folder.resolve("film.mkv"))).overwrite()))
                .containsExactly("film.mkv");
    }

    @Test
    void findsNamesThatAreTakenAsTheyAre() throws IOException {
        make("s-%d.png", "s-1.png", "v-%d.mkv", "v-1.mkv", "q-%i-%d.png", "q-1-1.png");

        assertThat(existing("-i", "a.mkv", "-update", "1", HERE + "s-%d.png")).containsExactly("s-%d.png");
        assertThat(existing("-i", "a.mkv", "-f", "matroska", HERE + "s-%d.png")).containsExactly("s-%d.png");
        assertThat(existing("-i", "a.mkv", HERE + "v-%d.mkv")).containsExactly("v-%d.mkv");
        assertThat(existing("-i", "a.mkv", HERE + "q-%i-%d.png")).containsExactly("q-%i-%d.png");
    }

    @Test
    void findsAPlaylistAndTheSegmentsThatTheCallerNamed() throws IOException {
        make("l.m3u8", "q0.ts", "q7.ts", "l0.ts");

        assertThat(existing("-i", "a.mkv", HERE + "l.m3u8")).containsExactly("l.m3u8");
        assertThat(existing("-i", "a.mkv", "-hls_segment_filename", HERE + "q%d.ts", HERE + "new.m3u8"))
                .containsExactly("q0.ts", "q7.ts");
        assertThat(existing("-i", "a.mkv", "-hls_segment_filename", HERE + "l0.ts", HERE + "new.m3u8"))
                .containsExactly("l0.ts");
        assertThat(existing(
                "-i", "a.mkv", "-hls_segment_filename", HERE + "q%d.ts", "-strftime", "1", HERE + "new.m3u8"))
                .isEmpty();
        assertThat(existing(
                "-i", "a.mkv", "-start_number", "5", "-hls_segment_filename", HERE + "q%d.ts", HERE + "new.m3u8"))
                .containsExactly("q7.ts");
    }

    @Test
    void findsTheSegmentsOfTwoPlaylists() throws IOException {
        make("q0.ts", "r0.ts");

        assertThat(existing(
                "-i", "a.mkv", "-hls_segment_filename", HERE + "q%d.ts", "-new_switch", "l.m3u8",
                "-hls_segment_filename", HERE + "r%d.ts", "m.m3u8"))
                .containsExactly("q0.ts", "r0.ts");
    }

    /** In these names, FFmpeg leaves other percent signs as they are. */
    @ParameterizedTest
    @CsvSource({"100%-%d.ts, 100%-0.ts", "a%%-%d.ts, a%%-0.ts", "a%i%d-%03d.ts, a%i4-004.ts"})
    void readsTheNamesOfHlsSegmentsLikeFFmpeg(String name, String counts) throws IOException {
        make(counts, "a%-0.ts");

        assertThat(existing("-i", "a.mkv", "-hls_segment_filename", HERE + name, HERE + "new.m3u8"))
                .containsExactly(counts);
    }

    @Test
    void findsTheListOfTheParts() throws IOException {
        make("list.csv");

        assertThat(existing(
                "-i", "a.mkv", "-f", "segment", "-segment_list", HERE + "list.csv", HERE + "part-%d.mkv"))
                .containsExactly("list.csv");
    }

    @Test
    void refusesNothingWithoutNeed() throws IOException {
        make("in-1.png", "cover.jpg", "x-1", "cam-1.png", "null.mkv", "v-1.mkv");

        assertThat(existing("-i", HERE + "in-%d.png", HERE + "new.mkv")).isEmpty();
        assertThat(existing("-i", "a.mkv", "-attach", HERE + "cover.jpg", HERE + "new.mkv")).isEmpty();
        assertThat(existing("-i", "a.mkv", "-metadata", "title=x-%d", HERE + "new.mkv")).isEmpty();
        assertThat(existing("-i", "a.mkv", "-strftime", "1", HERE + "cam-%d.png")).isEmpty();
        for (String option : List.of("-metadata", "-metadata:s:v:0", "-vf", "-filter:v")) {
            assertThat(existing("-i", "a.mkv", "-start_number", "2", option, "title=a.b", HERE + "cam-%d.png"))
                    .isEmpty();
        }
        assertThat(existing("-i", "a.mkv", "-start_number", "2", "-vf", "fps=1.5", "-c:v", "png", HERE + "cam-%d.png"))
                .isEmpty();
        assertThat(existing("-i", "a.mkv", "-f", "null", HERE + "null.mkv")).isEmpty();
        assertThat(existing("-i", "a.mkv", "-f", "null", "-")).isEmpty();
        assertThat(existing("-i", "a.mkv", HERE + "v-%d.mkv")).isEmpty();
        assertThat(existing("-i", "a.mkv", HERE + "missing/s-%d.png")).isEmpty();
        assertThat(existing("-i", "a.mkv", HERE + "cover.jpg/s-%d.png")).isEmpty();
        assertThat(existing("-i", "a.mkv", "-f", "mpegts", "udp://127.0.0.1:9/s-%d.png")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"NUL", "/dev/null"})
    void doesNotCountADevice(String device) {
        assertThat(existing("-i", "a.mkv", "-f", "matroska", device)).isEmpty();
    }

    @Test
    void doesNotCountAFolder() throws IOException {
        Files.createDirectory(folder.resolve("s-1.png"));

        assertThat(existing("-i", "a.mkv", HERE + "s-%d.png")).isEmpty();
    }

    @Test
    void saysWhichFolderCantBeListed() throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"), "needs file modes");
        Path hidden = Files.createDirectory(folder.resolve("hidden"));
        Files.setPosixFilePermissions(hidden, PosixFilePermissions.fromString("-wx------"));
        try {
            assumeFalse(Files.isReadable(hidden), "root may list everything");
            assertThatExceptionOfType(UncheckedIOException.class)
                    .isThrownBy(() -> existing("-i", "a.mkv", HERE + "hidden/s-%d.png"))
                    .withMessage("Metopsis can't see which files exist in " + hidden);
        } finally {
            Files.setPosixFilePermissions(hidden, PosixFilePermissions.fromString("rwx------"));
        }
    }
}
