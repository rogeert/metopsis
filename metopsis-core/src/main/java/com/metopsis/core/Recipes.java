package com.metopsis.core;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Ready-made commands for what people want most often from a film.
 *
 * <pre>{@code
 * MediaInfo film = ffmpeg.probe(Path.of("holiday.mp4"));
 * ffmpeg.run(Recipes.audioOnly(film, Path.of("holiday.mp3")));
 * ffmpeg.run(Recipes.thumbnail(film, Path.of("holiday.jpg")));
 * }</pre>
 *
 * <p>Each one is a normal command: it can be started, given to a job engine, and told to {@link
 * FFmpegCommand#overwrite()} its files. The ending of the target decides what is made. A target that is also an input is
 * refused, because FFmpeg would destroy it.
 */
public final class Recipes {

    private Recipes() {}

    /**
     * Takes the sound out of a film, into a file that ends in {@code .m4a}, {@code .mp3}, {@code .opus}, {@code .flac} or
     * {@code .wav}.
     *
     * <p>If the sound of the film fits into that file as it is, it is copied: fast, and without loss. Otherwise it is
     * encoded in good quality. More than two channels then become stereo, except in FLAC and WAV.
     *
     * <p>If the film has several audio tracks, the one that players choose is taken. For another one, use {@link
     * Output#map(MediaStream)}. Tags are kept, and phones store the place of a recording in them. A cover is left out.
     *
     * <p>For {@link Progress#percentOf}, the length is that of the film.
     *
     * @param film what {@link FFmpeg#probe(Path)} says about it
     * @throws IllegalArgumentException if the film has no sound, the target has another ending, or it is the film itself
     */
    public static FFmpegCommand audioOnly(MediaInfo film, Path target) {
        SoundFormat format = SoundFormat.of(target);
        AudioStream sound = MainStreams.sound(film)
                .orElseThrow(() -> new IllegalArgumentException("There is no sound in " + RecipeCommand.nameOf(film) + "."));
        return RecipeCommand.of(
                List.of(film.input()), List.of(format.put(sound, Output.of(target).map(sound))), List.of(target));
    }

    /**
     * Makes one picture of a film, from a tenth of its length, because films often start black. The target ends in {@code
     * .jpg}, {@code .jpeg}, {@code .png} or {@code .webp}.
     *
     * <p>The picture is as large as the film, and upright. The colours of an HDR film look pale. A picture has no length,
     * so there is no percentage.
     *
     * @param film what {@link FFmpeg#probe(Path)} says about it
     * @throws IllegalArgumentException if there is no film besides a cover, the target has another ending, or it is the
     *     film itself
     */
    public static FFmpegCommand thumbnail(MediaInfo film, Path target) {
        return Thumbnails.one(film, Optional.empty(), OptionalInt.empty(), target);
    }

    /**
     * Makes one picture of a film, like {@link #thumbnail(MediaInfo, Path)}.
     *
     * @param at the time of the picture in the film
     * @throws IllegalArgumentException also if the time isn't in the film
     */
    public static FFmpegCommand thumbnail(MediaInfo film, Duration at, Path target) {
        return Thumbnails.one(film, Optional.of(at), OptionalInt.empty(), target);
    }

    /**
     * Makes one picture of a film, like {@link #thumbnail(MediaInfo, Path)}.
     *
     * @param at the time of the picture in the film
     * @param maxWidth the largest width in pixels, at least 16. A smaller film isn't made larger
     * @throws IllegalArgumentException also if the time isn't in the film
     */
    public static FFmpegCommand thumbnail(MediaInfo film, Duration at, int maxWidth, Path target) {
        return Thumbnails.one(film, Optional.of(at), OptionalInt.of(maxWidth), target);
    }

    /**
     * Makes several pictures that are spread evenly over a film. They get numbers: {@code holiday.jpg} becomes {@code
     * holiday-1.jpg}, {@code holiday-2.jpg} and so on, as {@link #thumbnailFiles(int, Path)} says. Everything else is like
     * {@link #thumbnail(MediaInfo, Path)}.
     *
     * @param count how many, from 1 to 20
     * @throws IllegalArgumentException also if the length of the film is unknown, or too short for so many
     */
    public static FFmpegCommand thumbnails(MediaInfo film, int count, Path target) {
        return Thumbnails.several(film, count, OptionalInt.empty(), target);
    }

    /**
     * Makes several pictures, like {@link #thumbnails(MediaInfo, int, Path)}.
     *
     * @param count how many, from 1 to 20
     * @param maxWidth the largest width in pixels, at least 16. A smaller film isn't made larger
     * @throws IllegalArgumentException also if the length of the film is unknown, or too short for so many
     */
    public static FFmpegCommand thumbnails(MediaInfo film, int count, int maxWidth, Path target) {
        return Thumbnails.several(film, count, OptionalInt.of(maxWidth), target);
    }

    /**
     * The files that {@link #thumbnails(MediaInfo, int, Path)} makes, in their order. The numbers have as many digits as the
     * last one, so that the files sort well.
     *
     * @param count how many, from 1 to 20
     */
    public static List<Path> thumbnailFiles(int count, Path target) {
        return Thumbnails.files(count, target);
    }
}
