package com.metopsis.core;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.IntStream;

/** Works out the command for pictures of a film. */
final class Thumbnails {

    private static final int MOST = 20;
    private static final int SMALLEST_WIDTH = 16;

    /** Films often start black. */
    private static final int PART_BEFORE_THE_PICTURE = 10;

    private static final Duration SHORT_FILM = Duration.ofSeconds(1);

    /** Used if the frame rate is unknown. */
    private static final double USUAL_FRAME_RATE = 25;
    private static final int FEWEST_FRAMES_IN_A_PART = 2;

    /** For every input and output: otherwise 20 pictures of a 4K film take 26 GB of memory instead of 2. */
    private static final String ONE_THREAD = "1";
    private static final String ONE_PICTURE = "1";
    private static final String YES = "1";

    private Thumbnails() {}

    static FFmpegCommand one(MediaInfo film, Optional<Duration> at, OptionalInt maxWidth, Path target) {
        VideoStream video = filmIn(film);
        Optional<Duration> end = StreamEnd.of(film, video);
        Duration time = at.orElseGet(() -> usualTime(end));
        checkIsInFilm(film, end, time);
        return command(film, video, List.of(time), maxWidth, List.of(target));
    }

    static FFmpegCommand several(MediaInfo film, int count, OptionalInt maxWidth, Path target) {
        List<Path> files = files(count, target);
        VideoStream video = filmIn(film);
        Duration length = StreamEnd.of(film, video).orElseThrow(() -> new IllegalArgumentException("The length of "
                + RecipeCommand.nameOf(film) + " is unknown, so pictures can't be spread over it. Take one picture"
                + " instead."));
        checkIsLongEnough(film, video, length, count);
        // The middle of each part, so never the very start or end.
        List<Duration> times = IntStream.range(0, count)
                .mapToObj(part -> length.multipliedBy(2L * part + 1).dividedBy(2L * count))
                .toList();
        return command(film, video, times, maxWidth, files);
    }

    static List<Path> files(int count, Path target) {
        if (count < 1 || count > MOST) {
            throw new IllegalArgumentException("The number of pictures goes from 1 to " + MOST + ", but is " + count
                    + ".");
        }
        PictureFormat.of(target);
        String name = target.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String number = "-%0" + String.valueOf(count).length() + "d";
        return IntStream.rangeClosed(1, count)
                .mapToObj(i -> target.resolveSibling(
                        name.substring(0, dot) + String.format(Locale.ROOT, number, i) + name.substring(dot)))
                .toList();
    }

    private static VideoStream filmIn(MediaInfo film) {
        return MainStreams.film(film).orElseThrow(() -> new IllegalArgumentException(
                "There is no film in " + RecipeCommand.nameOf(film) + ", only sound."));
    }

    private static Duration usualTime(Optional<Duration> end) {
        return end.filter(length -> length.compareTo(SHORT_FILM) >= 0)
                .map(length -> length.dividedBy(PART_BEFORE_THE_PICTURE))
                .orElse(Duration.ZERO);
    }

    private static void checkIsInFilm(MediaInfo film, Optional<Duration> end, Duration time) {
        if (time.isNegative()) {
            throw new IllegalArgumentException("The time of a picture must not be negative, but is " + time + ".");
        }
        end.filter(known -> time.compareTo(known) >= 0).ifPresent(known -> {
            throw new IllegalArgumentException("The picture of " + RecipeCommand.nameOf(film) + " ends at "
                    + ClockTime.of(known) + ", so there is none at " + ClockTime.of(time) + ".");
        });
    }

    private static void checkIsLongEnough(MediaInfo film, VideoStream video, Duration length, int count) {
        double frames = length.toNanos() / 1e9 * video.frameRate().orElse(USUAL_FRAME_RATE);
        int most = Math.max(1, (int) (frames / FEWEST_FRAMES_IN_A_PART));
        if (count > most) {
            throw new IllegalArgumentException(RecipeCommand.nameOf(film) + " is too short for " + count
                    + " pictures. Ask for at most " + most + ".");
        }
    }

    /** One input for each picture, because jumping to it is much faster than reading the whole film. */
    private static FFmpegCommand command(
            MediaInfo film, VideoStream video, List<Duration> times, OptionalInt maxWidth, List<Path> files) {
        String size = resizing(video, maxWidth).map(filter -> "," + filter).orElse("") + HdrFormat.toSdr(video)
                + PictureFormat.of(files.getFirst()).matrixFor(video);
        List<Input> inputs = new ArrayList<>();
        List<Output> outputs = new ArrayList<>();
        for (int i = 0; i < times.size(); i++) {
            Seek seek = Seek.to(times.get(i), film);
            inputs.add(seek.inWithEarlierPictures(film.input().option(Flag.THREADS.text(), ONE_THREAD)));
            Output output = seek.in(Output.of(files.get(i)).map(i, video))
                    .option(Flag.VIDEO_FILTER.text(), SteadyPicture.filter(film, video, seek.jump()) + size);
            outputs.add(PictureFormat.of(files.get(i)).encode(output)
                    .option(Flag.VIDEO_FRAMES.text(), ONE_PICTURE)
                    .option(Flag.ONE_PICTURE_FILE.text(), YES)
                    .option(Flag.THREADS.text(), ONE_THREAD));
        }
        FFmpegCommand command = RecipeCommand.of(inputs, outputs, files);
        HdrFormat.warnAbout(video, files.getFirst());
        return command;
    }

    /** Empty if FFmpeg gives the right size by itself. */
    private static Optional<String> resizing(VideoStream video, OptionalInt maxWidth) {
        maxWidth.ifPresent(width -> Arguments.requireAtLeast(SMALLEST_WIDTH, width, "The width"));
        ShownSize shown = ShownSize.of(video);
        double scale = Math.min(1, maxWidth.orElse(Integer.MAX_VALUE) / shown.width());
        if (scale == 1 && ShownSize.isGivenByFFmpeg(video)) {
            return Optional.empty();
        }
        return Optional.of("scale=" + pixels(shown.width() * scale) + ":" + pixels(shown.height() * scale)
                + ",setsar=1");
    }

    private static long pixels(double size) {
        return Math.max(1, Math.round(size));
    }
}
