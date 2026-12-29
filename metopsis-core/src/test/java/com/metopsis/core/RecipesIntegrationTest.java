package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.within;

import com.metopsis.core.RunResult.Ending;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Runs the recipes with the installed FFmpeg, and looks at what they made. */
@Timeout(30)
class RecipesIntegrationTest {

    /** Encoders add a few milliseconds, FFmpeg 6.1 more than 9.1. */
    private static final Duration TOLERANCE = Duration.ofMillis(100);

    private static FFmpeg ffmpeg;

    @TempDir
    private static Path films;

    @TempDir
    private Path folder;

    @BeforeAll
    static void makeFilms() throws Exception {
        TestSystem.requireNamesWithAnyLetters();
        ffmpeg = InstalledFFmpeg.get();
        InstalledFFmpeg.generate(films,
                "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=4", "-f", "lavfi", "-i", "sine=d=4:r=48000",
                "-f", "lavfi", "-i", "anoisesrc=d=4:r=48000", "-map", "0", "-map", "1", "-map", "2",
                "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-c:a", "aac",
                "-ac:a:0", "2", "-filter:a:1", "pan=5.1(side)|c0=c0|c1=c0|c2=c0|c3=c0|c4=c0|c5=c0",
                "-disposition:a:0", "0", "-disposition:a:1", "default", "-metadata", "title=Holiday", "film.mkv");
        for (String ending : List.of(".mp4", ".mkv", ".ts")) {
            InstalledFFmpeg.generate(films,
                    "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=20", "-itsoffset", "6", "-f", "lavfi", "-i",
                    "aevalsrc='sin(5529*t)*between(t,12,12.2)':d=13:s=48000", "-f", "lavfi", "-i", "sine=d=5:r=48000",
                    "-map", "0", "-map", "1", "-map", "2", "-c:v", "libx264", "-g", "50", "-pix_fmt", "yuv420p",
                    "-c:a", "aac", "beep-at-18" + ending);
            InstalledFFmpeg.generate(films,
                    "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=5", "-f", "lavfi", "-i", "sine=d=10:r=48000",
                    "-c:v", "libx264", "-g", "50", "-pix_fmt", "yuv420p", "-c:a", "aac", "long-sound" + ending);
        }
        InstalledFFmpeg.generate(films, "-i", "beep-at-18.mp4", "-map", "0", "-c:v", "mpeg2video", "-q:v", "2", "-g",
                "50", "-c:a", "mp2", "-b:a", "192k", "beep-at-18.mpg");
        InstalledFFmpeg.generate(films, "-i", "long-sound.mp4", "-c:v", "mpeg2video", "-q:v", "2", "-g", "50",
                "-c:a", "mp2", "long-sound.mpg");
        for (String ending : List.of(".mp4", ".mkv")) {
            // One grey for 5 seconds, then a lighter one.
            InstalledFFmpeg.generate(films,
                    "-f", "lavfi", "-i", "color=s=320x180:r=25:d=20,geq=lum='40+40*floor(T/5)':cb=128:cr=128,"
                            + "select='not(mod(n,125))'",
                    "-f", "lavfi", "-i", "sine=d=20:r=48000", "-fps_mode", "vfr", "-c:v", "libx264", "-pix_fmt",
                    "yuv420p", "-c:a", "aac", "slides" + ending);
        }
        InstalledFFmpeg.generate(films, "-display_rotation", "90", "-i", "long-sound.mp4", "-c", "copy", "upright.mp4");
        InstalledFFmpeg.generate(films, "-i", "long-sound.mp4", "-map", "0:v", "-c", "copy", "silent.mp4");
    }

    private static MediaInfo film(String name) throws InterruptedException {
        return ffmpeg.probe(films.resolve(name));
    }

    /** With the signs that people use in names. */
    private Path in(String name) throws Exception {
        return Files.createDirectories(folder.resolve("it's 100% ü 你")).resolve(name);
    }

    private static void assertLasts(Duration expected, MediaInfo info) {
        assertThat(info.duration().orElseThrow()).isBetween(expected.minus(TOLERANCE), expected.plus(TOLERANCE));
    }

    @ParameterizedTest
    @CsvSource({"s.m4a, aac, 6", "s.mp3, mp3, 2", "s.opus, opus, 2", "s.flac, flac, 6", "s.wav, pcm_s16le, 6"})
    void takesTheSoundOutOfAFilm(String name, String codec, int channels) throws Exception {
        Path target = in(name);

        RunResult result = ffmpeg.run(Recipes.audioOnly(film("film.mkv"), target));

        assertThat(result.ending()).isEqualTo(Ending.COMPLETED);
        MediaInfo info = ffmpeg.probe(target);
        assertThat(info.streams()).singleElement().isInstanceOfSatisfying(AudioStream.class, sound -> {
            assertThat(sound.codecName()).contains(codec);
            assertThat(sound.channels()).isEqualTo(channels);
        });
        assertLasts(Duration.ofSeconds(4), info);
    }

    /** 1 if the picture is the one at this time in the film, and less the more it differs. */
    private double likeness(Path picture, String film, Duration at) throws Exception {
        Path log = folder.resolve("likeness.txt");
        // The frame is counted, so that it doesn't depend on how FFmpeg jumps to a time.
        InstalledFFmpeg.generate(folder,
                "-i", picture.toString(), "-i", films.resolve(film).toString(), "-lavfi",
                "[1:v]select=eq(n\\," + at.toMillis() / 40 + "),scale=320:180[f];[0:v]scale=320:180[p];"
                        + "[p][f]ssim=stats_file=likeness.txt",
                "-f", "null", "-");
        Matcher all = Pattern.compile("All:([0-9.]+)").matcher(Files.readString(log));
        assertThat(all.find()).isTrue();
        return Double.parseDouble(all.group(1));
    }

    @ParameterizedTest
    @CsvSource({
        "long-sound.mp4, p.jpg", "long-sound.mp4, p.png", "long-sound.mp4, p.webp",
        "long-sound.mkv, p.jpg", "long-sound.ts, p.jpg", "long-sound.mpg, p.jpg"
    })
    void makesThePictureOfTheWantedTime(String film, String name) throws Exception {
        Path target = in(name);
        // Not exactly 3400: in an MKV with AAC, FFmpeg 6.1 counts from 0.021 s before the film.
        Duration at = Duration.ofMillis(3410);

        ffmpeg.run(Recipes.thumbnail(film(film), at, target));

        assertThat(likeness(target, film, at)).isGreaterThan(0.95);
        assertThat(likeness(target, film, at.plusMillis(200))).isLessThan(0.95);
    }

    @ParameterizedTest
    @ValueSource(strings = {"long-sound.mp4", "long-sound.mkv", "long-sound.ts"})
    void spreadsPicturesOverThePictureAndNotTheSound(String film) throws Exception {
        Path target = in("p.jpg");

        ffmpeg.run(Recipes.thumbnails(film(film), 12, 160, target));

        assertThat(Recipes.thumbnailFiles(12, target)).allSatisfy(file -> {
            VideoStream picture = ffmpeg.probe(file).videoStreams().getFirst();
            assertThat(List.of(picture.width(), picture.height())).containsExactly(160, 90);
        });
        assertThat(target).doesNotExist();
    }

    @Test
    void turnsAFilmFromAPhone() throws Exception {
        Path target = in("p.png");

        ffmpeg.run(Recipes.thumbnail(film("upright.mp4"), target));

        VideoStream picture = ffmpeg.probe(target).videoStreams().getFirst();
        assertThat(List.of(picture.width(), picture.height())).containsExactly(180, 320);
    }

    /** As if ffprobe didn't know that the sound is longer than the picture. */
    @Test
    void saysSoIfThereIsNoPictureAtThatTime() throws Exception {
        MediaInfo film = Films.of(Input.of(films.resolve("long-sound.mkv")), Films.video(0, 320, 180));
        FFmpegCommand command = Recipes.thumbnail(film, Duration.ofSeconds(7), in("p.jpg"));

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.run(command))
                .withMessageContaining("Nothing is there at the wanted time. Choose an earlier one.");
    }

    private static long framesIn(MediaInfo info) {
        return Long.parseLong(info.videoStreams().getFirst().properties().get("nb_frames"));
    }

    /** One track of the film starts after this part, and the other one has ended before it. */
    @ParameterizedTest
    @ValueSource(strings = {"beep-at-18.mp4", "beep-at-18.mkv", "beep-at-18.ts", "beep-at-18.mpg"})
    void cutsAPartWithoutAnySound(String film) throws Exception {
        Path target = in("part.mp4");

        ffmpeg.run(Recipes.trim(film(film), Duration.ofMillis(5200), Duration.ofMillis(5800), target));

        MediaInfo info = ffmpeg.probe(target);
        assertThat(framesIn(info)).isBetween(14L, 16L);
        assertThat(info.audioStreams()).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"beep-at-18.mp4", "beep-at-18.mkv", "beep-at-18.ts", "beep-at-18.mpg"})
    void keepsPictureAndSoundOfAPartInStep(String film) throws Exception {
        Path target = in("part.mp4");
        Duration from = Duration.ofSeconds(17);

        ffmpeg.run(Recipes.trim(film(film), from, Duration.ofSeconds(19), target));

        assertLasts(Duration.ofSeconds(2), ffmpeg.probe(target));
        // The other track comes first in an .mpg, because this one starts later.
        assertThat(startOfTheBeep(target, film.endsWith(".mpg") ? 1 : 0)).isCloseTo(1, within(0.05));
        Path picture = folder.resolve("in-the-part.png");
        ffmpeg.run(Recipes.thumbnail(ffmpeg.probe(target), Duration.ofSeconds(1), picture));
        // Exact to one picture: in this MPEG-TS, the picture starts half of one after the sound, and is rounded up.
        double exact = likeness(picture, film, Duration.ofSeconds(18));
        double before = likeness(picture, film, Duration.ofMillis(17_960));
        assertThat(Math.max(exact, before)).isGreaterThan(0.95);
    }

    private double startOfTheBeep(Path file, int track) throws Exception {
        InstalledFFmpeg.generate(folder, "-i", file.toString(), "-map", "0:a:" + track, "-af",
                "silencedetect=n=-40dB:d=0.1,ametadata=print:file=beep.txt", "-f", "null", "-");
        Matcher end = Pattern.compile("silence_end=([0-9.]+)").matcher(Files.readString(folder.resolve("beep.txt")));
        assertThat(end.find()).isTrue();
        return Double.parseDouble(end.group(1));
    }

    /** In a slideshow or a recording of a screen, a picture can be older than the part that shows it. */
    @ParameterizedTest
    @CsvSource({"slides.mp4, 6, 9, 30", "slides.mp4, 6, 14, 30", "slides.mkv, 6, 9, 25", "slides.mkv, 6, 14, 25"})
    void keepsAPictureThatStays(String film, int from, int to, int frameRate) throws Exception {
        Path target = in("part.mp4");
        Path picture = in("p.png");

        ffmpeg.run(Recipes.trim(film(film), Duration.ofSeconds(from), Duration.ofSeconds(to), target));
        ffmpeg.run(Recipes.thumbnail(film(film), Duration.ofSeconds(from), picture));

        MediaInfo part = ffmpeg.probe(target);
        assertLasts(Duration.ofSeconds(to - from), part);
        assertThat(framesIn(part)).isEqualTo((long) (to - from) * frameRate);
        int grey = greyAt(Duration.ofSeconds(5), films.resolve(film));
        assertThat(greyAt(Duration.ZERO, films.resolve(film))).as("the picture before").isLessThan(grey - 20);
        assertThat(greyAt(Duration.ofSeconds(10), films.resolve(film))).as("the next one").isGreaterThan(grey + 20);
        assertThat(greyAt(Duration.ZERO, target)).isCloseTo(grey, within(3));
        assertThat(greyAt(Duration.ZERO, picture)).isCloseTo(grey, within(3));
    }

    /** How light the picture is that comes at this time or next, from 0 to 255. */
    private int greyAt(Duration time, Path file) throws Exception {
        InstalledFFmpeg.generate(folder, "-i", file.toString(), "-vf",
                "select='gte(t," + time.toSeconds() + ")',scale=2:2,format=gray", "-fps_mode", "passthrough",
                "-frames:v", "1", "-f", "rawvideo", "grey.raw");
        return Byte.toUnsignedInt(Files.readAllBytes(folder.resolve("grey.raw"))[0]);
    }

    /** MKV rounds times to milliseconds. These starts are half a picture away from the next one. */
    @ParameterizedTest
    @CsvSource({"24000/1001, 3483", "30/1, 1050", "60000/1001, 8000"})
    void neitherLosesNorDoublesPictures(String rate, long from) throws Exception {
        Path film = in("film.mkv");
        // The first line of the picture counts in binary, so that no two pictures are alike after encoding.
        InstalledFFmpeg.generate(folder, "-f", "lavfi", "-i", "color=black:s=192x64:r=" + rate
                        + ":d=11,geq=lum='16+219*mod(floor(N/pow(2,floor(X/16))),2)':cb=128:cr=128",
                "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", film.toString());

        ffmpeg.run(Recipes.trim(ffmpeg.probe(film), Duration.ofMillis(from), Duration.ofMillis(from + 2000),
                in("p.mp4")));

        InstalledFFmpeg.generate(folder, "-i", in("p.mp4").toString(), "-vf", "scale=12:1:flags=area,format=gray",
                "-f", "rawvideo", "numbers.raw");
        byte[] bits = Files.readAllBytes(folder.resolve("numbers.raw"));
        List<Integer> numbers = new ArrayList<>();
        for (int start = 0; start < bits.length; start += 12) {
            int number = 0;
            for (int bit = 0; bit < 12; bit++) {
                number += Byte.toUnsignedInt(bits[start + bit]) > 127 ? 1 << bit : 0;
            }
            numbers.add(number);
        }
        assertThat(numbers).hasSizeGreaterThan(40)
                .isEqualTo(IntStream.range(0, numbers.size()).mapToObj(i -> numbers.getFirst() + i).toList());
    }

    /** H.264 can't have it, and films for browsers and archives do. */
    @Test
    void cutsAFilmOfAnOddSize() throws Exception {
        Path odd = in("odd.mkv");
        InstalledFFmpeg.generate(folder, "-f", "lavfi", "-i", "testsrc2=s=321x181:r=25:d=2", "-c:v", "ffv1",
                odd.toString());

        ffmpeg.run(Recipes.trim(ffmpeg.probe(odd), Duration.ofSeconds(1), Duration.ofSeconds(2), in("part.mp4")));

        VideoStream picture = ffmpeg.probe(in("part.mp4")).videoStreams().getFirst();
        assertThat(List.of(picture.width(), picture.height())).containsExactly(320, 180);
    }

    @Test
    void cutsH265FastIntoAFileForApplePlayers() throws Exception {
        Path film = in("film.mkv");
        InstalledFFmpeg.generate(folder, "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=2", "-c:v", "libx265",
                "-preset", "ultrafast", film.toString());

        ffmpeg.run(Recipes.trimFast(ffmpeg.probe(film), Duration.ZERO, Duration.ofSeconds(1), in("part.m4v")));

        assertThat(ffmpeg.probe(in("part.m4v")).videoStreams().getFirst().properties())
                .containsEntry("codec_tag_string", "hvc1");
    }

    /** A copied track would say the length of the film that the part comes from. */
    @Test
    void takesFlacOutOfAPartWithItsOwnLength() throws Exception {
        Path film = in("film.mkv");
        InstalledFFmpeg.generate(folder, "-i", films.resolve("long-sound.mp4").toString(), "-c:v", "copy", "-c:a",
                "flac", film.toString());
        ffmpeg.run(Recipes.trimFast(ffmpeg.probe(film), Duration.ZERO, Duration.ofSeconds(2), in("part.mkv")));

        ffmpeg.run(Recipes.audioOnly(ffmpeg.probe(in("part.mkv")), in("part.flac")));

        assertLasts(Duration.ofSeconds(2), ffmpeg.probe(in("part.flac")));
    }

    /** As if ffprobe didn't know that the sound is longer than the picture. */
    @Test
    void failsIfAPartHasOnlySound() throws Exception {
        MediaInfo film = Films.of(Input.of(films.resolve("long-sound.mkv")), Films.video(0, 320, 180),
                Films.audio(1, 1, Map.of()));
        FFmpegCommand command = Recipes.trim(film, Duration.ofSeconds(7), Duration.ofSeconds(9), in("part.mp4"));

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.run(command))
                .withMessageContaining("Nothing is there at the wanted time. Choose an earlier one.");
        MediaInfo known = film("long-sound.mkv");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.trim(known, Duration.ofSeconds(7), Duration.ofSeconds(9), in("part.mp4")))
                .withMessageContaining("The picture of long-sound.mkv ends at 0:05");
    }

    @ParameterizedTest
    @CsvSource({"mp4, mp4", "mp4, mkv", "mkv, mp4", "mkv, mkv"})
    void cutsFastFromTheKeyFrameBefore(String ending, String newEnding) throws Exception {
        Path target = in("part." + newEnding);

        ffmpeg.run(Recipes.trimFast(
                film("beep-at-18." + ending), Duration.ofSeconds(9), Duration.ofSeconds(12), target));

        MediaInfo info = ffmpeg.probe(target);
        // MP4 hides the second before, and MKV shows it.
        assertThat(info.duration().orElseThrow()).isBetween(Duration.ofMillis(2900), Duration.ofMillis(4400));
        assertThat(info.audioStreams()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"s.m4a", "s.mp3", "s.opus", "s.flac", "s.wav"})
    void cutsSoundFiles(String name) throws Exception {
        Path whole = in(name);
        ffmpeg.run(Recipes.audioOnly(film("film.mkv"), whole));
        Path part = in("part-" + name);

        ffmpeg.run(Recipes.trim(ffmpeg.probe(whole), Duration.ofSeconds(1), Duration.ofMillis(2500), part));
        assertLasts(Duration.ofMillis(1500), ffmpeg.probe(part));

        if (!name.endsWith(".flac")) {
            ffmpeg.run(Recipes.trimFast(ffmpeg.probe(whole), Duration.ofSeconds(1), Duration.ofMillis(2500), part)
                    .overwrite());
            assertLasts(Duration.ofMillis(1500), ffmpeg.probe(part));
        }
    }

    @Test
    void joinsFilmsOfDifferentKinds() throws Exception {
        Path target = in("all.mp4");
        List<Progress> updates = new CopyOnWriteArrayList<>();
        // 10 seconds with 5 of picture, 5 without sound, 4, and 10 again.
        FFmpegCommand command = Recipes.join(
                List.of(film("long-sound.mp4"), film("silent.mp4"), film("film.mkv"), film("upright.mp4")), target);

        ffmpeg.run(command, updates::add);

        MediaInfo info = ffmpeg.probe(target);
        assertLasts(Duration.ofSeconds(29), info);
        // The last sound ends earlier, and FFmpeg 7 and 8 report the time of the track that is furthest behind.
        assertThat(updates.getLast().time()).isBetween(
                Duration.ofMillis(Version.parse(ffmpeg.version()).filter(version -> version.major() == 7
                        || version.major() == 8).isPresent() ? 23_800 : 28_800),
                Duration.ofMillis(29_200));
        assertThat(info.streams()).hasSize(2);
        VideoStream picture = info.videoStreams().getFirst();
        assertThat(List.of(picture.width(), picture.height())).containsExactly(320, 180);
        // While only its sound goes on, the last picture of the first film stays.
        assertShows(target, Duration.ofSeconds(7), "long-sound.mp4", Duration.ofMillis(4960));
        assertShows(target, Duration.ofSeconds(12), "silent.mp4", Duration.ofSeconds(2));
        assertShows(target, Duration.ofSeconds(17), "film.mkv", Duration.ofSeconds(2));
    }

    private void assertShows(Path film, Duration at, String original, Duration atInOriginal) throws Exception {
        Path picture = folder.resolve("shown.png");
        double best = 0;
        // Exact to one picture: FFmpeg 6.1 can add one where a film begins, for the picture and the sound.
        for (long number = at.toMillis() / 40 - 1; number <= at.toMillis() / 40 + 1; number++) {
            // As a player shows it: a picture stays until the next one comes.
            InstalledFFmpeg.generate(folder, "-y", "-i", film.toString(), "-vf",
                    "fps=25,select=eq(n\\," + number + ")", "-frames:v", "1", "-update", "1", picture.toString());
            best = Math.max(best, likeness(picture, original, atInOriginal));
        }
        assertThat(best).isGreaterThan(0.93);
    }

    /** Copied, these two would get longer, because the hidden pictures before each part come back. */
    @Test
    void joinsFastParts() throws Exception {
        List<MediaInfo> parts = new ArrayList<>();
        for (int start : List.of(3, 7)) {
            Path part = in("part-" + start + ".mp4");
            ffmpeg.run(Recipes.trimFast(
                    film("beep-at-18.mp4"), Duration.ofSeconds(start), Duration.ofSeconds(start + 2), part));
            parts.add(ffmpeg.probe(part));
        }
        Path target = in("all.mp4");

        ffmpeg.run(Recipes.join(parts, target));

        assertLasts(parts.getFirst().duration().orElseThrow().plus(parts.getLast().duration().orElseThrow()),
                ffmpeg.probe(target));
    }

    @Test
    void failsIfAFilmIsGone() throws Exception {
        Path gone = Files.copy(films.resolve("film.mkv"), in("gone.mkv"));
        FFmpegCommand command = Recipes.join(List.of(film("film.mkv"), ffmpeg.probe(gone)), in("all.mp4"));
        Files.delete(gone);

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.run(command))
                .withMessageContaining("No such file or directory");
        assertThat(in("all.mp4")).doesNotExist();
    }

    /** FFmpeg 9.1 never finishes these with 192 kbit/s, or with 64 for the low rate. */
    @ParameterizedTest
    @ValueSource(ints = {48_000, 32_000, 16_000})
    void finishesShortMonoSoundsInSilence(int sampleRate) throws Exception {
        MediaInfo mono = ffmpeg.probe(InstalledFFmpeg.voice(folder.resolve("mono.mkv"), sampleRate));

        ffmpeg.run(Recipes.audioOnly(mono, in("mono.m4a")));
        ffmpeg.run(Recipes.trim(mono, Duration.ofMillis(100), Duration.ofSeconds(3), in("part.mp4")));
        ffmpeg.run(Recipes.join(List.of(mono, mono), in("all.mp4")));
        ffmpeg.run(HlsPackage.of(mono, in("stream")).audioKbps(192));

        for (String result : List.of("mono.m4a", "part.mp4", "all.mp4")) {
            assertThat(ffmpeg.probe(in(result)).audioStreams().getFirst().sampleRate()).as(result).isEqualTo(48_000);
        }
        assertLasts(Duration.ofSeconds(3), ffmpeg.probe(in("mono.m4a")));
        assertLasts(Duration.ofSeconds(6), ffmpeg.probe(in("all.mp4")));
    }

    /** The sound of the first film ends before its picture. The next one must not start with its sound too early. */
    @Test
    void keepsFilmsInStepAfterOneWithShortSound() throws Exception {
        Path cut = in("cut.mp4");
        ffmpeg.run(Recipes.trim(film("beep-at-18.mp4"), Duration.ofMillis(5200), Duration.ofSeconds(9), cut));
        Path target = in("all.mp4");

        ffmpeg.run(Recipes.join(List.of(ffmpeg.probe(cut), film("beep-at-18.mkv")), target));

        assertLasts(Duration.ofMillis(23_800), ffmpeg.probe(target));
        assertThat(startOfTheBeep(target, 0)).isCloseTo(3.8 + 18, within(0.1));
        assertShows(target, Duration.ofMillis(3800 + 18_000), "beep-at-18.mkv", Duration.ofSeconds(18));
    }
}
