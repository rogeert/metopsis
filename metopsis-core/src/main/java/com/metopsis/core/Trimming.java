package com.metopsis.core;

import com.metopsis.core.RecipeCommand.FailsOn;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** Works out the command for a part of a film or a sound file. */
final class Trimming {

    /** So much sound a part has at least. Then a missing picture is all that can be missing. */
    private static final Duration LEAST_SOUND = Duration.ofMillis(100);

    /** Keeps late sound in its place, adds silence, and gives the silence times, without which it could be dropped. */
    private static final String FILL_WITH_SILENCE =
            "aresample=async=1:first_pts=0,apad=whole_dur=%s,asetpts=N/SR/TB";

    private Trimming() {}

    static FFmpegCommand exact(MediaInfo source, Duration from, Duration to, Path target, VideoEncoder encoder) {
        checkTimes(from, to);
        Optional<VideoStream> film = MainStreams.film(source);
        Seek seek = Seek.to(from, source);
        Duration length = to.minus(from);
        if (film.isEmpty()) {
            Output output = seek.in(Output.of(target)).duration(length);
            SoundFormat format = SoundFormat.of(target);
            AudioStream sound = soundIn(source);
            checkIsBefore(source.duration(), from, RecipeCommand.nameOf(source));
            return command(seek.in(source.input()), format.encode(sound, output.map(sound)), target,
                    FailsOn.EMPTY_STREAM)
                    .expectedLength(lengthOfPart(source, from, to));
        }
        FilmFormat.checkForEncoding(target);
        checkIsBefore(StreamEnd.of(source, film.get()), from, pictureOf(source));
        Output output = seek.in(FilmFormat.into(target)).duration(length).map(film.get());
        output = FilmFormat.encodePicture(with(source.audioStreams(), output), encoder)
                .videoFilter(VideoFilter.of(FilmFormat.filtersFor(source, film.get(), seek.jump())));
        if (!source.audioStreams().isEmpty()) {
            output = FilmFormat.encodeSound(output, source.audioStreams()).option(
                    Flag.AUDIO_FILTER.text(),
                    FILL_WITH_SILENCE.formatted(Arguments.seconds(seek.rest().plus(LEAST_SOUND))));
        }
        FFmpegCommand command =
                command(seek.inWithEarlierPictures(source.input()), output, target, FailsOn.EMPTY_STREAM);
        HdrFormat.warnAbout(film.get(), target);
        LeftOut.warnAboutSubtitles(List.of(source), target);
        return command.expectedLength(lengthOfPart(source, from, to));
    }

    static FFmpegCommand fast(MediaInfo source, Duration from, Duration to, Path target) {
        checkTimes(from, to);
        Optional<VideoStream> film = MainStreams.film(source);
        Seek seek = new Seek(from, Duration.ZERO);
        Duration length = to.minus(from);
        if (film.isEmpty()) {
            AudioStream sound = soundIn(source);
            checkCanBeCopied(source, sound, SoundFormat.of(target), target);
            checkIsBefore(knownFor(source, source.duration(), from), from, RecipeCommand.nameOf(source));
            Output output = Output.of(target).duration(length).copyAudio().map(sound);
            return command(seek.in(source.input()), output, target, FailsOn.EMPTY_FILE)
                    .expectedLength(lengthOfPart(source, from, to));
        }
        FilmFormat.checkForCopying(target);
        if (Seek.isWrongIn(source)) {
            throw new IllegalArgumentException("A fast part of " + RecipeCommand.nameOf(source)
                    + " would start without a picture, because it is an MPEG file. Cut it exactly instead.");
        }
        // The last picture doesn't count: FFmpeg reports success for it, but players show nothing.
        Optional<Duration> lastPicture = knownFor(source, StreamEnd.of(source, film.get()), from)
                .map(end -> end.minus(lengthOfAPicture(film.get())));
        checkIsBefore(lastPicture, from, pictureOf(source));
        Output output = FilmFormat.into(target).duration(length).copyAudio().map(film.get());
        output = FilmFormat.copyPicture(with(tracksThatReach(from, source), output), film.get(), target);
        FFmpegCommand command = command(seek.in(source.input()), output, target, FailsOn.EMPTY_FILE);
        LeftOut.warnAboutSubtitles(List.of(source), target);
        return command.expectedLength(lengthOfPart(source, from, to));
    }

    private static void checkTimes(Duration from, Duration to) {
        if (from.isNegative()) {
            throw new IllegalArgumentException("The start of a part must not be negative, but is " + from + ".");
        }
        if (to.compareTo(from) <= 0) {
            throw new IllegalArgumentException("The end of a part must be after its start, but it goes from "
                    + ClockTime.of(from) + " to " + (to.isNegative() ? to : ClockTime.of(to)) + ".");
        }
    }

    private static Optional<Duration> lengthOfPart(MediaInfo source, Duration from, Duration to) {
        Duration end = source.duration().filter(known -> known.compareTo(to) < 0).orElse(to);
        return Optional.of(end.minus(from)).filter(Duration::isPositive);
    }

    private static AudioStream soundIn(MediaInfo source) {
        return MainStreams.sound(source).orElseThrow(() -> new IllegalArgumentException(
                "There is no film and no sound in " + RecipeCommand.nameOf(source) + "."));
    }

    private static String pictureOf(MediaInfo film) {
        return "The picture of " + RecipeCommand.nameOf(film);
    }

    private static void checkIsBefore(Optional<Duration> end, Duration from, String what) {
        end.filter(known -> from.compareTo(known) >= 0).ifPresent(known -> {
            throw new IllegalArgumentException(what + " ends at " + ClockTime.of(known) + ", so no part can start at "
                    + ClockTime.of(from) + ". Choose an earlier start.");
        });
    }

    /** Nothing would notice that a copied part starts after the end. */
    private static Optional<Duration> knownFor(MediaInfo source, Optional<Duration> end, Duration from) {
        if (end.isEmpty() && !from.isZero()) {
            throw new IllegalArgumentException("The length of " + RecipeCommand.nameOf(source)
                    + " is unknown, so a fast part can only start at 0. Cut it exactly instead.");
        }
        return end;
    }

    private static Duration lengthOfAPicture(VideoStream film) {
        return film.frameRate().isPresent()
                ? Duration.ofNanos(Math.round(Duration.ofSeconds(1).toNanos() / film.frameRate().getAsDouble()))
                : Duration.ZERO;
    }

    private static void checkCanBeCopied(MediaInfo source, AudioStream sound, SoundFormat format, Path target) {
        if (!format.canHold(sound)) {
            throw new IllegalArgumentException("The sound of " + RecipeCommand.nameOf(source) + " doesn't fit into "
                    + target.getFileName() + " as it is. Keep the ending, or cut it exactly.");
        }
        if (format == SoundFormat.FLAC) {
            throw new IllegalArgumentException("A copied part of a FLAC file would still say that it has the old"
                    + " length. Cut it exactly instead, which loses nothing either.");
        }
    }

    /** FFmpeg copies the end of a track that is over, and the part then starts there, long before its picture. */
    private static List<AudioStream> tracksThatReach(Duration from, MediaInfo source) {
        return source.audioStreams().stream()
                .filter(sound -> StreamEnd.of(source, sound).filter(end -> end.compareTo(from) <= 0).isEmpty())
                .toList();
    }

    private static Output with(List<AudioStream> tracks, Output output) {
        Output complete = output;
        for (AudioStream sound : tracks) {
            complete = complete.map(sound);
        }
        return complete;
    }

    private static FFmpegCommand command(
            Input input, Output output, Path target, FailsOn failsOn) {
        return RecipeCommand.of(
                List.of(input), List.of(FilmFormat.withoutChapters(output)), List.of(target), failsOn);
    }
}
