package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Cut;
import java.util.Arrays;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.metopsis.cli.InstalledFFmpeg;
import com.metopsis.cli.TestMedia;
import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.IfTaken;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.cli.protocol.NewJob;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegCommand;
import com.metopsis.core.MediaInfo;
import com.metopsis.core.VideoCodec;
import com.metopsis.core.VideoEncoder;
import com.metopsis.engine.EngineSettings;
import com.metopsis.engine.JobEngine;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** With a real FFmpeg, one job at a time. */
@Timeout(60)
class ServiceJobsTest {

    private static final EngineSettings SETTINGS = EngineSettings.defaults().withMaxRunning(1).withKeptFinished(2);
    private static final Settings SLOW = new Settings.Options(List.of(TestMedia.slowOptions()));
    private static final Settings COPY =
            new Settings.Codecs(Picture.COPY, Quality.NORMAL, PictureSize.ORIGINAL, Sound.COPY);

    /** Ten pictures. */
    private static final Settings PICTURES = new Settings.Options(List.of("-r", "1"));

    private static final Settings STREAMING = new Settings.Streaming();

    @TempDir
    private Path folder;

    private FFmpeg ffmpeg;
    private JobEngine engine;
    private ServiceJobs jobs;
    private Path film;

    @BeforeEach
    void start() throws Exception {
        ffmpeg = InstalledFFmpeg.orSkip();
        engine = JobEngine.create(ffmpeg, SETTINGS);
        jobs = jobs(ffmpeg::graphicsCard);
        film = TestMedia.film(ffmpeg, folder.resolve("film.mkv"), "320x180", 10);
    }

    @AfterEach
    void stop() throws InterruptedException {
        if (jobs != null) {
            jobs.end();
            engine.close();
        }
    }

    private ServiceJobs jobs(JobTasks.GraphicsCard card) throws Exception {
        ServiceJobs made = new ServiceJobs(
                engine, SETTINGS, new JobTasks(new InputProbe(ffmpeg), card),
                new JobListFile(folder.resolve("jobs.dat")));
        made.load();
        made.begin();
        return made;
    }

    @Test
    void convertsAndTellsWhatItDid() throws Exception {
        Answer.Added added = jobs.add(job(film, "film.mp4", IfTaken.NUMBER, COPY));

        JobRow row = awaitEnd(added.number());

        assertThat(row.state()).isEqualTo(JobStatus.COMPLETED);
        assertThat(row.name()).isEqualTo("film.mkv");
        assertThat(ffmpeg.probe(folder.resolve("film.mp4")).videoStreams()).hasSize(1);
        assertThat(jobs.details(1).output()).isEqualTo(folder.resolve("film.mp4").toString());
    }

    @Test
    void neverTakesANameThatIsUsedByAFileOrAJob() throws Exception {
        Files.writeString(folder.resolve("a.mp4"), "mine");

        assertThat(jobs.add(job(film, "a.mp4", IfTaken.NUMBER, SLOW)).output()).endsWith("a-2.mp4");
        assertThat(jobs.add(job(film, "a.mp4", IfTaken.NUMBER, SLOW)).output()).endsWith("a-3.mp4");
        assertThat(jobs.freeName(List.of(film.toString()), folder.resolve("a.mp4").toString(), COPY).output())
                .endsWith("a-4.mp4");
        assertThat(jobs.add(job(film, "film.mkv", IfTaken.NUMBER, SLOW)).output()).endsWith("film-2.mkv");
        assertThat(folder.resolve("a.mp4")).hasContent("mine");
    }

    @Test
    void refusesWhatWouldDestroyAFile() throws Exception {
        Path other = Files.writeString(folder.resolve("other.mp4"), "mine");
        jobs.add(job(film, "running.mkv", IfTaken.NUMBER, SLOW));
        jobs.add(job(film, "waiting.mp4", IfTaken.NUMBER, SLOW));

        assertRefused(Refusal.OUTPUT_EXISTS, () -> jobs.add(job(film, "other.mp4", IfTaken.REFUSE, COPY)));
        assertRefused(Refusal.OUTPUT_IS_INPUT, () -> jobs.add(job(film, "film.mkv", IfTaken.REPLACE, COPY)));
        assertRefused(Refusal.OUTPUT_IS_INPUT, () -> jobs.add(job(film, "x/../film.mkv", IfTaken.REPLACE, COPY)));
        assertRefused(Refusal.OUTPUT_IN_USE, () -> jobs.add(job(other, "film.mkv", IfTaken.REPLACE, COPY)));
        assertRefused(Refusal.OUTPUT_IN_USE, () -> jobs.add(job(film, "waiting.mp4", IfTaken.REPLACE, COPY)));
        assertRefused(
                Refusal.INPUT_UNFINISHED,
                () -> jobs.add(job(folder.resolve("running.mkv"), "new.mp4", IfTaken.NUMBER, COPY)));
        assertRefused(Refusal.NO_FOLDER, () -> jobs.add(job(film, "none/new.mp4", IfTaken.NUMBER, COPY)));
        assertRefused(
                Refusal.INVALID,
                () -> jobs.add(job(film, "new.mp4", IfTaken.NUMBER, new Settings.Options(List.of("-y")))));
        assertThat(jobs.list("").jobs()).hasSize(2);
        assertThat(other).hasContent("mine");
    }

    @Test
    void protectsTheInputUnderAllItsNames() throws Exception {
        Path link = Files.createLink(folder.resolve("hard link.mkv"), film);
        long size = Files.size(film);

        assertRefused(Refusal.OUTPUT_IS_INPUT, () -> jobs.add(job(film, "hard link.mkv", IfTaken.REPLACE, COPY)));
        jobs.add(job(film, "running.mkv", IfTaken.NUMBER, SLOW));
        Path other = TestMedia.film(ffmpeg, folder.resolve("other.mkv"), "320x180", 1);
        assertRefused(Refusal.OUTPUT_IN_USE, () -> jobs.add(job(other, "hard link.mkv", IfTaken.REPLACE, COPY)));
        NewJob address = new NewJob(
                film.toUri().toString().replace("file:/", "file:///"), film.toString(), IfTaken.REPLACE, COPY,
                Optional.empty());
        assertRefused(Refusal.UNKNOWN_ADDRESS, () -> jobs.add(address));
        assertThat(link).hasSize(size);
    }

    @Test
    void clientsThatAddAtTheSameTimeGetDifferentNames() throws Exception {
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<String>> outputs = IntStream.range(0, 20)
                    .mapToObj(_ -> executor.submit(() -> jobs.add(job(film, "a.mp4", IfTaken.NUMBER, SLOW)).output()))
                    .toList();
            assertThat(outputs).extracting(Future::get).doesNotHaveDuplicates();
        }
    }

    @Test
    void replacesAFileIfAsked() throws Exception {
        Files.writeString(folder.resolve("old.mp4"), "old");

        Answer.Added added = jobs.add(job(film, "old.mp4", IfTaken.REPLACE, COPY));

        assertThat(awaitEnd(added.number()).state()).isEqualTo(JobStatus.COMPLETED);
        assertThat(Files.size(folder.resolve("old.mp4"))).isGreaterThan(1000);
    }

    @Test
    void neverReplacesASeriesUnasked() throws Exception {
        Path mine = Files.writeString(folder.resolve("s-004.png"), "mine");

        assertThatExceptionOfType(RefusedException.class)
                .isThrownBy(() -> jobs.add(job(film, "s-%03d.png", IfTaken.REFUSE, PICTURES)))
                .satisfies(e -> assertThat(e.answer())
                        .isEqualTo(new Answer.Refused(Refusal.OUTPUT_EXISTS, mine.toString())));
        Answer.Added numbered = jobs.add(job(film, "s-%03d.png", IfTaken.NUMBER, PICTURES));

        assertThat(numbered.output()).endsWith("s-%03d-2.png");
        assertThat(awaitEnd(numbered.number()).state()).isEqualTo(JobStatus.COMPLETED);
        assertThat(folder.resolve("s-001-2.png")).exists();
        assertThat(folder.resolve("s-001.png")).doesNotExist();
        assertThat(mine).hasContent("mine");
        assertThat(jobs.add(job(film, "s-%03d.png", IfTaken.NUMBER, PICTURES)).output()).endsWith("s-%03d-3.png");
    }

    @Test
    void replacesASeriesIfAskedAndLeavesTheRest() throws Exception {
        Path first = Files.writeString(folder.resolve("s-001.png"), "old");
        Path rest = Files.writeString(folder.resolve("s-900.png"), "mine");

        long number = jobs.add(job(film, "s-%03d.png", IfTaken.REPLACE, PICTURES)).number();

        assertThat(awaitEnd(number).state()).isEqualTo(JobStatus.COMPLETED);
        assertThat(Files.size(first)).isGreaterThan(100);
        assertThat(rest).hasContent("mine");
    }

    @Test
    void neverReplacesAFileOfASeriesThatIsBeingRead() throws Exception {
        Path picture = Files.writeString(folder.resolve("s-001.png"), "mine");
        Files.writeString(folder.resolve("t-001.png"), "mine");
        Files.createLink(folder.resolve("t-002.png"), picture);
        assertRefused(Refusal.OUTPUT_IS_INPUT, () -> jobs.add(job(picture, "s-%03d.png", IfTaken.REPLACE, PICTURES)));
        assertThatExceptionOfType(RefusedException.class)
                .isThrownBy(() -> jobs.add(job(picture, "t-%03d.png", IfTaken.REPLACE, PICTURES)))
                .satisfies(e -> assertThat(e.answer()).as("names the right file").isEqualTo(
                        new Answer.Refused(Refusal.OUTPUT_IS_INPUT, folder.resolve("t-002.png").toString())));

        jobs.add(job(film, "running.mkv", IfTaken.NUMBER, SLOW));
        jobs.add(job(picture, "waiting.mkv", IfTaken.NUMBER, COPY));

        assertRefused(Refusal.OUTPUT_IN_USE, () -> jobs.add(job(film, "s-%03d.png", IfTaken.REPLACE, PICTURES)));
        assertRefused(Refusal.OUTPUT_IN_USE, () -> jobs.add(job(film, "t-%03d.png", IfTaken.REPLACE, PICTURES)));
        assertThat(picture).hasContent("mine");
    }

    @Test
    void neverReplacesASeriesBehindAnotherOutput() throws Exception {
        Path mine = Files.writeString(folder.resolve("s-001.png"), "mine");
        Settings two = new Settings.Options(
                List.of("-f", "mp4", "-an", folder.resolve("one.mp4").toString(), "-r", "1"));

        long number = jobs.add(job(film, "s-%03d.png", IfTaken.NUMBER, two)).number();

        assertThat(awaitEnd(number).state()).isEqualTo(JobStatus.COMPLETED);
        assertThat(folder.resolve("s-001-2.png")).exists();
        assertThat(mine).hasContent("mine");
    }

    /** An hour of film has 90,000 pictures. The limit is loose, because the disk may be busy. */
    @Test
    void answersInTimeForALargeSeries() throws Exception {
        for (int i = 1; i <= 5000; i++) {
            Files.createFile(folder.resolve("s-" + i + ".png"));
        }
        jobs.add(job(film, "running.mkv", IfTaken.NUMBER, SLOW));
        for (IfTaken ifTaken : List.of(IfTaken.NUMBER, IfTaken.REPLACE)) {
            assertThat(Duration.ofNanos(timeOf(() -> jobs.add(job(film, "s-%d.png", ifTaken, PICTURES)))))
                    .isLessThan(Duration.ofSeconds(4));
        }
    }

    private static long timeOf(ThrowingCallable action) throws Exception {
        long start = System.nanoTime();
        assertThatCode(action).doesNotThrowAnyException();
        return System.nanoTime() - start;
    }

    /** No number in the name of the main output would help, so the search for one must not go on for ever. */
    @Test
    void refusesIfAnotherOutputAmongTheOptionsExists() throws Exception {
        Path second = Files.writeString(folder.resolve("second.mkv"), "mine");
        Settings two = new Settings.Options(List.of("-c", "copy", second.toString(), "-c", "copy"));

        for (IfTaken ifTaken : List.of(IfTaken.NUMBER, IfTaken.REFUSE)) {
            assertThatExceptionOfType(RefusedException.class)
                    .isThrownBy(() -> jobs.add(job(film, "new.mkv", ifTaken, two)))
                    .satisfies(e -> assertThat(e.answer())
                            .isEqualTo(new Answer.Refused(Refusal.OUTPUT_EXISTS, second.toString())));
        }
        assertThat(second).hasContent("mine");
    }

    @Test
    void stopsRunningAndWaitingJobs() throws Exception {
        long running = jobs.add(job(film, "a.mp4", IfTaken.NUMBER, SLOW)).number();
        long waiting = jobs.add(job(film, "b.mp4", IfTaken.NUMBER, SLOW)).number();
        awaitProgress(running);

        assertThat(jobs.list("").unfinishedFiles()).containsExactly(folder.resolve("a.mp4").toString());
        assertThat(jobs.stopAll()).isEqualTo(new Answer.JobsStopping(1, 1, true));

        assertThat(awaitEnd(running).state()).isEqualTo(JobStatus.STOPPED);
        assertThat(awaitEnd(waiting).state()).isEqualTo(JobStatus.CANCELLED);
        assertThat(ffmpeg.probe(folder.resolve("a.mp4")).videoStreams()).hasSize(1);
        assertThat(folder.resolve("b.mp4")).doesNotExist();
        assertThat(jobs.stop(running)).isEqualTo(new Answer.JobsStopping(0, 0, true));
    }

    @Test
    void explainsAFailureInOneLine() throws Exception {
        Path broken = Files.writeString(folder.resolve("broken.mp4"), "no film");

        long number = jobs.add(job(broken, "new.mp4", IfTaken.NUMBER, COPY)).number();

        assertThat(awaitEnd(number).reason()).contains("The input is damaged or not a media file");
        assertThat(jobs.details(number).errors()).isNotEmpty();
    }

    @Test
    void forgetsOldJobsButNeverReusesTheirNumbers() throws Exception {
        for (int i = 1; i <= 4; i++) {
            long number = jobs.add(job(film, "a.mp4", IfTaken.NUMBER, COPY)).number();
            assertThat(number).isEqualTo(i);
            awaitEnd(number);
        }

        // A job has ended a moment before the oldest one makes room.
        while (jobs.list("").jobs().size() > 2) {
            Thread.sleep(20);
        }
        assertThat(jobs.list("").jobs()).extracting(JobRow::number).containsExactly(3L, 4L);
        assertRefused(Refusal.UNKNOWN_JOB, () -> jobs.details(1));
        assertRefused(Refusal.UNKNOWN_JOB, () -> jobs.stop(99));
    }

    @Test
    void closesOnlyWithoutUnfinishedJobsUnlessAsked() throws Exception {
        jobs.add(job(film, "a.mp4", IfTaken.NUMBER, SLOW));

        assertRefused(Refusal.JOBS_UNFINISHED, () -> jobs.beginClosing(false));
        jobs.add(job(film, "b.mp4", IfTaken.NUMBER, SLOW));
        assertThat(jobs.beginClosing(true)).isEqualTo(2);
        assertRefused(Refusal.STOPPING, () -> jobs.add(job(film, "c.mp4", IfTaken.NUMBER, COPY)));
        assertThat(jobs.state(1, "9").stopping()).isTrue();
    }

    @Test
    void phonesGetAtMost720LinesHoweverTheFilmIsTurned() throws Exception {
        assertThat(phoneSizeOf("1920x1080")).isEqualTo("1280x720");
        assertThat(phoneSizeOf("1080x1920")).isEqualTo("720x1280");
        assertThat(phoneSizeOf("321x181")).isEqualTo("320x180");
    }

    @Test
    void makesAFolderForStreaming() throws Exception {
        Answer.Added added = jobs.add(job(film, "film-stream", IfTaken.NUMBER, STREAMING));

        assertThat(awaitEnd(added.number()).state()).isEqualTo(JobStatus.COMPLETED);
        assertThat(ffmpeg.probe(folder.resolve("film-stream").resolve("master.m3u8")).audioStreams()).isNotEmpty();
        assertThat(jobs.add(job(film, "film-stream", IfTaken.NUMBER, STREAMING)).output()).endsWith("film-stream-2");
    }

    @Test
    void replacesOnlyFoldersForStreaming() throws Exception {
        Path stream = folder.resolve("film-stream");
        awaitEnd(jobs.add(job(film, "film-stream", IfTaken.REFUSE, STREAMING)).number());

        assertRefused(Refusal.OUTPUT_EXISTS, () -> jobs.add(job(film, "film-stream", IfTaken.REFUSE, STREAMING)));
        long again = jobs.add(job(film, "film-stream", IfTaken.REPLACE, STREAMING)).number();
        assertThat(awaitEnd(again).state()).isEqualTo(JobStatus.COMPLETED);

        Path mine = Files.writeString(stream.resolve("notes.txt"), "mine");
        long refused = jobs.add(job(film, "film-stream", IfTaken.REPLACE, STREAMING)).number();
        assertThat(awaitEnd(refused).reason()).contains("Its folder has other files in it and was left alone");
        assertThat(mine).hasContent("mine");
        assertThat(stream.resolve("master.m3u8")).exists();
    }

    /** Replacing a folder deletes what is in it. */
    @Test
    void neverReplacesAFolderThatIsBeingRead() throws Exception {
        awaitEnd(jobs.add(job(film, "source", IfTaken.REFUSE, STREAMING)).number());
        Path inside = folder.resolve("source/video/360p/index.m3u8");
        Path file = Files.writeString(folder.resolve("file"), "mine");

        assertRefused(
                Refusal.INPUT_INSIDE_OUTPUT, () -> jobs.add(job(inside, "source", IfTaken.REPLACE, STREAMING)));
        assertRefused(Refusal.NOT_A_FOLDER, () -> jobs.add(job(film, "file", IfTaken.REPLACE, STREAMING)));

        long reading = jobs.add(job(inside, "copy.mkv", IfTaken.NUMBER, SLOW)).number();
        assertRefused(Refusal.OUTPUT_IN_USE, () -> jobs.add(job(film, "source", IfTaken.REPLACE, STREAMING)));
        jobs.stop(reading);
        awaitEnd(reading);

        jobs.add(job(film, "running.mkv", IfTaken.NUMBER, SLOW));
        jobs.add(job(film, "source", IfTaken.REPLACE, STREAMING));
        assertRefused(Refusal.INPUT_UNFINISHED, () -> jobs.add(job(inside, "copy.mkv", IfTaken.NUMBER, COPY)));
        assertRefused(
                Refusal.OUTPUT_IN_USE, () -> jobs.add(job(film, "source/new.mkv", IfTaken.REFUSE, COPY)));
        assertRefused(
                Refusal.OUTPUT_IN_USE, () -> jobs.add(job(film, "source/new.mkv", IfTaken.NUMBER, COPY)));
        assertThat(inside).exists();
        assertThat(file).hasContent("mine");
    }

    @Test
    void refusesStreamingWithoutAPicture() throws Exception {
        Path sound = folder.resolve("sound.flac");
        ffmpeg.run(FFmpegCommand.raw("-f", "lavfi", "-i", "sine=d=1", sound.toString()));

        assertRefused(Refusal.INVALID, () -> jobs.add(job(sound, "stream", IfTaken.NUMBER, STREAMING)));
        assertRefused(
                Refusal.UNREADABLE_INPUT,
                () -> jobs.add(job(folder.resolve("none.mkv"), "stream", IfTaken.NUMBER, STREAMING)));
    }

    @ParameterizedTest
    @EnumSource(names = {"H264", "H265"})
    void encodesOnTheGraphicsCard(Picture picture) throws Exception {
        VideoEncoder card = InstalledFFmpeg.cardOrSkip(ffmpeg, JobCommand.codecOf(picture));
        Settings settings = new Settings.Codecs(
                picture, Quality.NORMAL, PictureSize.ORIGINAL, Sound.AAC, EncodeOn.GRAPHICS_CARD);

        long number = jobs.add(job(film, "card.mkv", IfTaken.NUMBER, settings)).number();

        assertThat(awaitEnd(number).reason()).isEmpty();
        assertThat(jobs.details(number).settings()).isEqualTo(settings);
        // Only Matroska files name the encoder.
        assertThat(Files.readString(folder.resolve("card.mkv"), StandardCharsets.ISO_8859_1))
                .contains(card.toString());
    }

    @Test
    void convertsHdrColoursForOrdinaryScreens() throws Exception {
        Path hdr = folder.resolve("hdr.mp4");
        ffmpeg.run(FFmpegCommand.raw("-f", "lavfi", "-i", "color=red:s=320x180:d=1", "-vf",
                "setparams=color_trc=smpte2084:color_primaries=bt2020:colorspace=bt2020nc", "-c:v", "libx264",
                hdr.toString()));
        Settings settings = new Settings.Codecs(
                Picture.H264, Quality.NORMAL, PictureSize.ORIGINAL, Sound.NONE, EncodeOn.PROCESSOR);

        long number = jobs.add(job(hdr, "usual.mp4", IfTaken.NUMBER, settings)).number();

        assertThat(awaitEnd(number).reason()).isEmpty();
        assertThat(ffmpeg.probe(folder.resolve("usual.mp4")).videoStreams().getFirst().properties())
                .containsEntry("color_transfer", "bt709").containsEntry("color_space", "bt709");
    }

    @Test
    void makesAFolderForStreamingOnTheGraphicsCard() throws Exception {
        InstalledFFmpeg.cardOrSkip(ffmpeg, VideoCodec.H264);

        long number = jobs.add(
                job(film, "stream", IfTaken.NUMBER, new Settings.Streaming(EncodeOn.GRAPHICS_CARD))).number();

        assertThat(awaitEnd(number).reason()).isEmpty();
        assertThat(folder.resolve("stream/master.m3u8")).exists();
    }

    /** The probe fails like FFmpeg without a card. */
    @Test
    void refusesTheGraphicsCardIfThereIsNone() throws Exception {
        jobs.end();
        jobs = jobs(codec -> {
            ffmpeg.probe(folder.resolve("none"));
            throw new AssertionError(codec);
        });
        Settings codecs = new Settings.Codecs(
                Picture.H264, Quality.NORMAL, PictureSize.ORIGINAL, Sound.AAC, EncodeOn.GRAPHICS_CARD);

        assertRefused(Refusal.NO_GRAPHICS_CARD, () -> jobs.add(job(film, "new.mp4", IfTaken.NUMBER, codecs)));
        assertRefused(
                Refusal.NO_GRAPHICS_CARD,
                () -> jobs.add(job(film, "new", IfTaken.NUMBER, new Settings.Streaming(EncodeOn.GRAPHICS_CARD))));
        assertThat(jobs.list("run").jobs()).isEmpty();
    }

    @Test
    void makesWhatTheRecipesSay() throws Exception {
        Path other = TestMedia.film(ffmpeg, folder.resolve("other.mp4"), "160x120", 2);
        Settings exact = part(1, 3, Cut.EXACT);
        long sound = jobs.add(job(film, "a.mp3", IfTaken.NUMBER, new Settings.Audio())).number();
        long picture = jobs.add(job(film, "b.jpg", IfTaken.NUMBER,
                new Settings.OnePicture(Optional.of(Duration.ofSeconds(4)), Optional.of(100L)))).number();
        assertThat(awaitEnd(sound).reason()).isEmpty();
        assertThat(awaitEnd(picture).reason()).isEmpty();
        long part = jobs.add(job(film, "c.mp4", IfTaken.NUMBER, exact)).number();
        assertThat(awaitEnd(part).reason()).isEmpty();
        assertThat(jobs.details(part).settings()).isEqualTo(exact);
        assertThat(awaitEnd(jobs.add(job(film, "d.mkv", IfTaken.NUMBER, part(8, null, Cut.FAST))).number()).reason())
                .isEmpty();
        NewJob join = join("e.mp4", film, other, film);
        Answer.Added joined = jobs.add(join);
        assertThat(awaitEnd(joined.number()).reason()).isEmpty();

        assertThat(jobs.details(joined.number()).row().name()).isEqualTo("film.mkv and 2 more");
        assertThat(jobs.details(joined.number()).inputs()).isEqualTo(join.inputs());
        assertThat(ffmpeg.probe(folder.resolve("a.mp3")).videoStreams()).isEmpty();
        assertThat(ffmpeg.probe(folder.resolve("b.jpg")).videoStreams().getFirst().width()).isEqualTo(100);
        assertThat(lengthOf("c.mp4")).isBetween(1.9, 2.1);
        assertThat(lengthOf("d.mkv")).isBetween(1.9, 10.1);
        assertThat(lengthOf("e.mp4")).isBetween(21.9, 22.2);
    }

    private double lengthOf(String name) throws Exception {
        return ffmpeg.probe(folder.resolve(name)).duration().orElseThrow().toMillis() / 1000.0;
    }

    private static Settings part(int from, Integer to, Cut cut) {
        return new Settings.Trim(
                Duration.ofSeconds(from), Optional.ofNullable(to).map(Duration::ofSeconds), cut, EncodeOn.PROCESSOR);
    }

    private NewJob join(String output, Path... films) {
        return new NewJob(Arrays.stream(films).map(Path::toString).toList(), folder.resolve(output).toString(),
                IfTaken.REPLACE, new Settings.Join(EncodeOn.PROCESSOR), Optional.empty());
    }

    @Test
    void neverReplacesOneOfSeveralPicturesUnasked() throws Exception {
        Path mine = Files.writeString(folder.resolve("p-3.jpg"), "mine");
        Files.writeString(folder.resolve("p.jpg"), "not in the way");
        Settings three = new Settings.Pictures(3, Optional.empty());

        assertThatExceptionOfType(RefusedException.class)
                .isThrownBy(() -> jobs.add(job(film, "p.jpg", IfTaken.REFUSE, three)))
                .satisfies(e -> assertThat(e.answer())
                        .isEqualTo(new Answer.Refused(Refusal.OUTPUT_EXISTS, mine.toString())));
        assertThat(jobs.freeName(List.of(film.toString()), folder.resolve("p.jpg").toString(), three).output())
                .endsWith("p-2.jpg");
        Answer.Added numbered = jobs.add(job(film, "p.jpg", IfTaken.NUMBER, three));
        assertThat(numbered.outputs()).containsExactly(
                file("p-2-1.jpg"), file("p-2-2.jpg"), file("p-2-3.jpg"));
        assertThat(awaitEnd(numbered.number()).reason()).isEmpty();
        assertThat(numbered.outputs()).allSatisfy(name -> assertThat(Path.of(name)).isNotEmptyFile());
        assertThat(mine).hasContent("mine");

        assertThat(awaitEnd(jobs.add(job(film, "p.jpg", IfTaken.REPLACE, three)).number()).reason()).isEmpty();
        assertThat(Files.size(mine)).isGreaterThan(100);
        assertThat(folder.resolve("p.jpg")).hasContent("not in the way");
    }

    private String file(String name) {
        return folder.resolve(name).toString();
    }

    @Test
    void protectsEveryInputAndOutput() throws Exception {
        Path second = Files.copy(film, folder.resolve("second.mkv"));
        Path other = Files.copy(film, folder.resolve("other.mkv"));
        jobs.add(job(other, "running.mkv", IfTaken.NUMBER, SLOW));
        assertRefused(Refusal.OUTPUT_IS_INPUT, () -> jobs.add(join("second.mkv", film, second)));

        jobs.add(join("all.mp4", film, second));
        jobs.add(job(other, "p.jpg", IfTaken.REFUSE, new Settings.Pictures(3, Optional.empty())));

        assertRefused(Refusal.OUTPUT_IN_USE, () -> jobs.add(job(other, "second.mkv", IfTaken.REPLACE, COPY)));
        assertRefused(Refusal.OUTPUT_IN_USE, () -> jobs.add(job(other, "p-2.jpg", IfTaken.REPLACE, COPY)));
        assertThat(jobs.add(job(other, "p-2.jpg", IfTaken.NUMBER, COPY)).output()).endsWith("p-2-2.jpg");
        assertThatExceptionOfType(RefusedException.class)
                .isThrownBy(() -> jobs.add(join("new.mp4", other, folder.resolve("all.mp4"))))
                .satisfies(e -> assertThat(e.answer())
                        .isEqualTo(new Answer.Refused(Refusal.INPUT_UNFINISHED, file("all.mp4"))));
    }

    @Test
    void saysWhichFilmCantBeRead() throws Exception {
        assertThatExceptionOfType(RefusedException.class)
                .isThrownBy(() -> jobs.add(join("new.mp4", film, folder.resolve("none.mkv"))))
                .satisfies(e -> {
                    assertThat(e.answer().reason()).isEqualTo(Refusal.UNREADABLE_INPUT);
                    assertThat(e.answer().detail()).startsWith("none.mkv: ");
                });
        assertRefused(Refusal.INVALID, () -> jobs.add(job(film, "a.txt", IfTaken.NUMBER, new Settings.Audio())));
        assertRefused(Refusal.INVALID, () -> jobs.add(
                job(film, "a.txt", IfTaken.NUMBER, new Settings.Pictures(3, Optional.empty()))));
        assertRefused(Refusal.INVALID, () -> jobs.add(job(film, "a.mp4", IfTaken.NUMBER, part(11, 12, Cut.EXACT))));
    }

    @Test
    void looksAgainAtAFilmThatHadToWait() throws Exception {
        Path changed = Files.copy(film, folder.resolve("changed.mkv"));
        Path deleted = Files.copy(film, folder.resolve("deleted.mkv"));
        long running = jobs.add(job(film, "running.mkv", IfTaken.NUMBER, SLOW)).number();
        long shorter = jobs.add(job(changed, "part.mp4", IfTaken.NUMBER, part(5, 7, Cut.EXACT))).number();
        long gone = jobs.add(join("new.mp4", film, deleted)).number();
        Files.delete(changed);
        TestMedia.film(ffmpeg, changed, "320x180", 2);
        Files.delete(deleted);
        jobs.stop(running);

        assertThat(awaitEnd(shorter).reason().orElseThrow()).contains("changed.mkv ends at 0:02");
        assertThat(awaitEnd(gone).reason().orElseThrow()).startsWith("FFmpeg can't read the input: deleted.mkv: ");
        assertThat(folder.resolve("new.mp4")).doesNotExist();
    }

    /** Only a picture is encoded on the card. */
    @Test
    void asksNoGraphicsCardForSound() throws Exception {
        Path sound = folder.resolve("sound.mp3");
        ffmpeg.run(FFmpegCommand.raw("-f", "lavfi", "-i", "sine=d=5", sound.toString()));
        jobs.end();
        jobs = jobs(codec -> {
            throw new AssertionError(codec);
        });

        long number = jobs.add(job(sound, "part.mp3", IfTaken.NUMBER, part(1, 3, Cut.EXACT).on(EncodeOn.GRAPHICS_CARD)))
                .number();

        assertThat(awaitEnd(number).reason()).isEmpty();
    }

    @Test
    void joinsOnTheGraphicsCard() throws Exception {
        VideoEncoder card = InstalledFFmpeg.cardOrSkip(ffmpeg, VideoCodec.H264);
        NewJob join = new NewJob(List.of(film.toString(), film.toString()), file("card.mkv"), IfTaken.NUMBER,
                new Settings.Join(EncodeOn.GRAPHICS_CARD), Optional.empty());

        assertThat(awaitEnd(jobs.add(join).number()).reason()).isEmpty();
        assertThat(Files.readString(folder.resolve("card.mkv"), StandardCharsets.ISO_8859_1))
                .contains(card.toString());
    }

    /** A voice recorder uses 16 kHz and mono. FFmpeg 9.1 never finishes this at that rate. */
    @Test
    void finishesTheRecordingOfAVoice() throws Exception {
        Path voice = folder.resolve("voice.wav");
        ffmpeg.run(FFmpegCommand.raw("-f", "lavfi", "-i",
                "aevalsrc='sin(2764*t)*between(t,1,1.2)+between(t,1.6,1.6005)+(random(0)*2-1)*between(t,2,2.2)'"
                        + ":d=3:s=16000",
                voice.toString()));
        Settings sound = new Settings.Codecs(Picture.NONE, Quality.NORMAL, PictureSize.ORIGINAL, Sound.AAC);

        long number = jobs.add(job(voice, "voice.m4a", IfTaken.REFUSE, sound)).number();

        assertThat(awaitEnd(number).state()).isEqualTo(JobStatus.COMPLETED);
    }

    /** "Trip 2.5" has no ending. */
    @Test
    void numbersStandBeforeTheEndingOnly() throws Exception {
        Files.createDirectory(folder.resolve("Trip 2.5-stream"));
        Files.createDirectory(folder.resolve("Dr. Who"));

        assertThat(jobs.freeName(
                List.of(film.toString()), folder.resolve("Trip 2.5-stream").toString(), STREAMING).output())
                .endsWith("Trip 2.5-stream-2");
        assertThat(jobs.freeName(
                List.of(film.toString()), folder.resolve("Dr. Who").toString(), STREAMING).output())
                .endsWith("Dr. Who-2");
    }

    private String phoneSizeOf(String size) throws Exception {
        Path input = folder.resolve(size + ".mkv");
        ffmpeg.run(FFmpegCommand.raw(
                "-f", "lavfi", "-i", "testsrc2=s=" + size + ":r=5:d=1", "-c:v", "ffv1", input.toString()));
        Settings phone = new Settings.Codecs(Picture.H264, Quality.NORMAL, PictureSize.PHONE, Sound.AAC);
        Answer.Added added = jobs.add(job(input, "phone.mp4", IfTaken.NUMBER, phone));
        assertThat(awaitEnd(added.number()).state()).isEqualTo(JobStatus.COMPLETED);
        MediaInfo result = ffmpeg.probe(Path.of(added.output()));
        return result.videoStreams().getFirst().width() + "x" + result.videoStreams().getFirst().height();
    }

    private NewJob job(Path input, String output, IfTaken ifTaken, Settings settings) {
        return new NewJob(
                input.toString(), folder.resolve(output).toString(), ifTaken, settings,
                Optional.of(Duration.ofSeconds(10)));
    }

    private JobRow awaitEnd(long number) throws Exception {
        while (!jobs.details(number).row().state().isFinished()) {
            Thread.sleep(20);
        }
        return jobs.details(number).row();
    }

    private void awaitProgress(long number) throws Exception {
        while (jobs.details(number).row().time().filter(Duration::isPositive).isEmpty()) {
            Thread.sleep(20);
        }
    }

    private static void assertRefused(Refusal reason, ThrowingCallable action) {
        assertThatExceptionOfType(RefusedException.class)
                .isThrownBy(action)
                .satisfies(e -> assertThat(e.answer().reason()).isEqualTo(reason));
    }
}
