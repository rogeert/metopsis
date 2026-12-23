package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Cut;
import java.util.stream.Stream;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Sound;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class JobListFileTest {

    private static final int VERSION_PLACE = 7;

    @TempDir
    private Path folder;

    private Path path;
    private JobListFile file;

    @BeforeEach
    void name() {
        path = folder.resolve("jobs.dat");
        file = new JobListFile(path);
    }

    @Test
    void startsEmptyAndGivesBackWhatWasSaved() throws Exception {
        assertThat(file.load()).isEqualTo(new JobListFile.Loaded(SavedList.EMPTY, Optional.empty()));

        file.save(SavedList.EMPTY);
        file.save(everything());

        assertThat(file.load()).isEqualTo(new JobListFile.Loaded(everything(), Optional.empty()));
        assertThat(folder).isDirectoryContaining(path::equals);
        assertThat(Files.list(folder)).hasSize(1);
    }

    /**
     * The file was saved by the first version that had one, and every later version must read it. If this fails, a
     * saved record or the name of an enum constant was changed. Don't change the file: give the new version its own
     * records.
     */
    @Test
    void readsAFileOfVersion1() throws Exception {
        putInPlace("jobs-version-1.hex");
        byte[] old = Files.readAllBytes(path);

        assertThat(file.load().list()).isEqualTo(listOf(settingsOfVersion1(), 1));
        assertThat(path).as("reading changes nothing").hasBinaryContent(old);
    }

    /** The same for version 2, whose jobs can have several inputs and outputs. */
    @Test
    void readsAFileOfVersion2() throws Exception {
        putInPlace("jobs-version-2.hex");
        byte[] saved = Files.readAllBytes(path);

        assertThat(file.load().list()).isEqualTo(everything());
        file.save(everything());
        assertThat(path).as("still written like this").hasBinaryContent(saved);
    }

    private void putInPlace(String name) throws IOException {
        try (InputStream saved = JobListFileTest.class.getResourceAsStream(name)) {
            String hex = new String(saved.readAllBytes(), StandardCharsets.US_ASCII).replaceAll("\\s", "");
            Files.write(path, HexFormat.of().parseHex(hex));
        }
    }

    @Test
    void noticesEveryChangedBit() throws Exception {
        file.save(new SavedList(
                3, List.of(job(3, JobStatus.WAITING, new SavedList.Making.Streaming(EncodeOn.PROCESSOR), 2))));
        byte[] good = Files.readAllBytes(path);
        for (int bit = 0; bit < good.length * Byte.SIZE; bit++) {
            byte[] bad = good.clone();
            bad[bit / Byte.SIZE] ^= (byte) (1 << bit % Byte.SIZE);
            Files.write(path, bad);
            try {
                assertThat(file.load().damagedCopy()).as("bit %d", bit).isPresent();
                Files.delete(folder.resolve("jobs-damaged.dat"));
            } catch (JobListFile.NewerVersionException e) {
                assertThat(bit / Byte.SIZE).isBetween(VERSION_PLACE - 3, VERSION_PLACE);
            }
        }
    }

    @Test
    void putsDamagedFilesAsideAndKeepsThemAll() throws Exception {
        for (String content : List.of("", "short", "This is not a list of jobs.")) {
            Files.writeString(path, content);
            JobListFile.Loaded loaded = file.load();
            assertThat(loaded.list()).isEqualTo(SavedList.EMPTY);
            assertThat(loaded.damagedCopy().orElseThrow()).hasContent(content);
            assertThat(path).doesNotExist();
        }
        assertThat(folder.resolve("jobs-damaged-3.dat")).exists();
    }

    @Test
    void leavesAFileOfANewerVersionAlone() throws Exception {
        file.save(everything());
        byte[] bytes = Files.readAllBytes(path);
        bytes[VERSION_PLACE]++;
        Files.write(path, bytes);

        assertThatExceptionOfType(JobListFile.NewerVersionException.class).isThrownBy(file::load);
        assertThat(path).hasBinaryContent(bytes);
    }

    /** A folder in the way of the new file is like a full disk: the new list can't be written. */
    @Test
    void keepsTheOldListIfTheNewOneCantBeWritten() throws Exception {
        file.save(everything());
        Files.createDirectories(folder.resolve("jobs.dat.new/full"));

        assertThatExceptionOfType(IOException.class).isThrownBy(() -> file.save(SavedList.EMPTY));

        assertThat(file.load().list()).isEqualTo(everything());
    }

    /** The system was switched off while the new list was being written. */
    @Test
    void ignoresAnUnfinishedNewFile() throws Exception {
        file.save(everything());
        Files.writeString(folder.resolve("jobs.dat.new"), "half");

        assertThat(file.load().list()).isEqualTo(everything());
        file.save(SavedList.EMPTY);
        assertThat(file.load().list()).isEqualTo(SavedList.EMPTY);
    }

    /** It can hold passwords, and a backup can carry it out of its private folder. */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void onlyTheUserMayReadIt() throws Exception {
        Files.writeString(folder.resolve("jobs.dat.new"), "left by a crash, for everyone to read");
        file.save(everything());

        assertThat(Files.getPosixFilePermissions(path))
                .containsExactlyInAnyOrder(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
    }

    /** With every kind of settings and every constant that can be saved. */
    private static SavedList everything() {
        List<SavedList.Making> settings = new ArrayList<>(settingsOfVersion1());
        settings.add(new SavedList.Making.Audio());
        settings.add(new SavedList.Making.OnePicture(Optional.empty(), Optional.of(640L)));
        settings.add(new SavedList.Making.OnePicture(Optional.of(Duration.ofMillis(1500)), Optional.empty()));
        settings.add(new SavedList.Making.Pictures(20, Optional.of(320L)));
        for (Cut cut : Cut.values()) {
            settings.add(new SavedList.Making.Trim(
                    Duration.ofSeconds(1), Optional.of(Duration.ofSeconds(2)), cut, EncodeOn.PROCESSOR));
        }
        settings.add(new SavedList.Making.Trim(
                Duration.ZERO, Optional.empty(), Cut.EXACT, EncodeOn.GRAPHICS_CARD));
        settings.add(new SavedList.Making.Join(EncodeOn.PROCESSOR));
        return listOf(settings, 3);
    }

    private static List<SavedList.Making> settingsOfVersion1() {
        List<SavedList.Making> settings = new ArrayList<>();
        for (Picture picture : Picture.values()) {
            settings.add(codecs(picture, Quality.NORMAL, PictureSize.ORIGINAL, Sound.AAC));
        }
        for (Quality quality : Quality.values()) {
            settings.add(codecs(Picture.H264, quality, PictureSize.ORIGINAL, Sound.AAC));
        }
        for (PictureSize size : PictureSize.values()) {
            settings.add(codecs(Picture.H264, Quality.NORMAL, size, Sound.AAC));
        }
        for (Sound sound : Sound.values()) {
            settings.add(codecs(Picture.H264, Quality.NORMAL, PictureSize.ORIGINAL, sound));
        }
        for (EncodeOn encodeOn : EncodeOn.values()) {
            settings.add(new SavedList.Making.Streaming(encodeOn));
        }
        settings.add(new SavedList.Making.Options(List.of("-vf", "", "drawtext=text='ü'")));
        return settings;
    }

    private static SavedList listOf(List<SavedList.Making> settings, int files) {
        List<SavedList.Job> jobs = new ArrayList<>();
        for (JobStatus status : JobStatus.values()) {
            jobs.add(job(jobs.size() + 1, status, settings.getFirst(), files));
        }
        settings.forEach(making -> jobs.add(job(jobs.size() + 1, JobStatus.WAITING, making, files)));
        return new SavedList(99, jobs);
    }

    private static SavedList.Making codecs(Picture picture, Quality quality, PictureSize size, Sound sound) {
        return new SavedList.Making.Codecs(picture, quality, size, sound, EncodeOn.PROCESSOR);
    }

    private static SavedList.Job job(
            long number, JobStatus status, SavedList.Making settings, int files) {
        boolean isEven = number % 2 == 0;
        Instant time = Instant.parse("2026-12-23T12:00:00.123Z");
        return new SavedList.Job(
                number, names("/films/", ".mkv", files), "/films/a.mp4", isEven, settings,
                Optional.of(Duration.ofSeconds(9)), isEven ? names("/real/", ".mkv", files) : List.of(),
                names("/real/", ".mp4", files),
                Optional.of(new SavedList.Mark(7, time)).filter(_ -> isEven), status,
                Optional.of(time).filter(_ -> isEven), Optional.of(time), Optional.of(Duration.ofMillis(1500)),
                Optional.of(12L), Optional.of("The disk is full").filter(_ -> isEven), List.of("one", "two"),
                switch (Math.toIntExact(number % 3)) {
                    case 0 -> new SavedList.Writer.Nobody();
                    case 1 -> new SavedList.Writer.Unknown();
                    default -> new SavedList.Writer.Process(4711, time);
                });
    }

    /** Such as {@code /films/a.mkv} and {@code /films/b.mkv}. */
    private static List<String> names(String folder, String ending, int count) {
        return Stream.of("a", "b", "c").limit(count).map(name -> folder + name + ending).toList();
    }
}
