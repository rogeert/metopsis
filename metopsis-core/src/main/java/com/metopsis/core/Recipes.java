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
 * ffmpeg.run(Recipes.trim(film, Duration.ofMinutes(2), Duration.ofMinutes(5), Path.of("beach.mp4")));
 * }</pre>
 *
 * <p>Each one is a normal command: it can be started, given to a job engine, and told to {@link
 * FFmpegCommand#overwrite()} its files. The ending of the target decides what is made. A target that is also an input
 * is refused, because FFmpeg would destroy it.
 */
public final class Recipes {

    private Recipes() {}

    /**
     * Takes the sound out of a film, into a file that ends in {@code .m4a}, {@code .mp3}, {@code .opus}, {@code .flac}
     * or {@code .wav}.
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
        AudioStream sound = MainStreams.sound(film).orElseThrow(
                () -> new IllegalArgumentException("There is no sound in " + RecipeCommand.nameOf(film) + "."));
        return RecipeCommand.of(
                List.of(film.input()), List.of(format.put(sound, Output.of(target).map(sound))), List.of(target));
    }

    /**
     * Makes one picture of a film, from a tenth of its length, because films often start black. The target ends in
     * {@code .jpg}, {@code .jpeg}, {@code .png} or {@code .webp}.
     *
     * <p>The picture is as large as the film, and upright. The colours of an HDR film are converted for
     * ordinary screens. A picture has no length, so there is no percentage.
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
     * Makes a smaller picture of a film, like {@link #thumbnail(MediaInfo, Path)}.
     *
     * @param maxWidth the largest width in pixels, at least 16. A smaller film isn't made larger
     */
    public static FFmpegCommand smallThumbnail(MediaInfo film, int maxWidth, Path target) {
        return Thumbnails.one(film, Optional.empty(), OptionalInt.of(maxWidth), target);
    }

    /**
     * Makes several pictures that are spread evenly over a film. They get numbers: {@code holiday.jpg} becomes {@code
     * holiday-1.jpg}, {@code holiday-2.jpg} and so on, as {@link #thumbnailFiles(int, Path)} says. Everything else is
     * like {@link #thumbnail(MediaInfo, Path)}.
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
     * The files that {@link #thumbnails(MediaInfo, int, Path)} makes, in their order. The numbers have as many digits
     * as the last one, so that the files sort well.
     *
     * @param count how many, from 1 to 20
     */
    public static List<Path> thumbnailFiles(int count, Path target) {
        return Thumbnails.files(count, target);
    }

    /**
     * Cuts out a part of a film or a sound file, exact to one picture. The part is encoded again in high quality, which
     * takes a while. It gets a steady frame rate, and a picture that stays for long, as in a recording of a screen, is
     * there from the start. {@link #trimFast} is much faster, but not exact.
     *
     * <p>The target of a film ends in {@code .mp4}, {@code .m4v}, {@code .mov} or {@code .mkv}. The film becomes H.264
     * with AAC sound, and keeps all its audio tracks. Subtitles, chapters and covers are left out, and the colours of
     * an HDR film are converted for ordinary screens. A sound file can have the endings that {@link #audioOnly} has.
     *
     * <p>For {@link Progress#percentOf}, the length is {@code to} minus {@code from}, or less if the film ends before.
     *
     * @param film what {@link FFmpeg#probe(Path)} says about it
     * @param to the end of the part. It may be after the end of the film
     * @throws IllegalArgumentException if the part isn't in the film, the target has another ending, or it is the film
     *     itself
     */
    public static FFmpegCommand trim(MediaInfo film, Duration from, Duration to, Path target) {
        return trim(film, from, to, target, VideoEncoder.onProcessor(VideoCodec.H264));
    }

    /**
     * Cuts out a part, like {@link #trim(MediaInfo, Duration, Duration, Path)}, and encodes the film on the graphics
     * card or the processor.
     *
     * @param encoder from {@link FFmpeg#graphicsCardOrProcessor(VideoCodec)}, for {@link VideoCodec#H264}
     */
    public static FFmpegCommand trim(
            MediaInfo film, Duration from, Duration to, Path target, VideoEncoder encoder) {
        return Trimming.exact(film, from, to, target, encoder);
    }

    /**
     * Cuts out a part of a film or a sound file by copying it: very fast, and without loss. It starts at the key frame
     * before {@code from}, often up to a few seconds earlier. MP4 hides that from most players, MKV shows it.
     *
     * <p>The target ends in {@code .mp4}, {@code .m4v}, {@code .mov}, {@code .mkv} or {@code .webm}, and must be able
     * to hold the film as it is: of these endings, that of the film itself always works. All audio tracks are kept, except those
     * that end before the part. Subtitles, chapters and covers are left out. A part of a sound file needs its own
     * ending, and can't be FLAC.
     *
     * <p>If the sound of an MKV is longer than its picture and the file doesn't say so, a start after the last picture
     * gives a file with sound only.
     *
     * @param film what {@link FFmpeg#probe(Path)} says about it
     * @param to the end of the part. It may be after the end of the film
     * @throws IllegalArgumentException if the part isn't in the film, the target has another ending, or it is the film
     *     itself. Also for MPEG files such as {@code .ts} and {@code .mpg}, and for another start than 0 if the length is unknown
     */
    public static FFmpegCommand trimFast(MediaInfo film, Duration from, Duration to, Path target) {
        return Trimming.fast(film, from, to, target);
    }

    /**
     * Joins films into one, in their order. They can be of any kind: the result is like the first one, with its size
     * and frame rate, at most 60 per second. Others get black bars if their shape is different.
     *
     * <p>The target ends in {@code .mp4}, {@code .m4v}, {@code .mov} or {@code .mkv}. The film becomes H.264 with
     * stereo AAC sound. Each film gives one audio track, the one that players choose, or silence. If its sound is
     * longer than its picture, the last picture stays until the sound ends. Subtitles, chapters and covers are left
     * out, and the colours of HDR films are converted for ordinary screens.
     *
     * <p>For {@link Progress#percentOf}, the length is the sum of all films.
     *
     * @param films what {@link FFmpeg#probe(Path)} says about them, from 2 to 50. A film can be there more than once
     * @throws IllegalArgumentException if one has no picture, the target has another ending, or it is one of the films
     */
    public static FFmpegCommand join(List<MediaInfo> films, Path target) {
        return join(films, target, VideoEncoder.onProcessor(VideoCodec.H264));
    }

    /**
     * Joins films, like {@link #join(List, Path)}, and encodes the result on the graphics card or the processor.
     *
     * @param encoder from {@link FFmpeg#graphicsCardOrProcessor(VideoCodec)}, for {@link VideoCodec#H264}
     */
    public static FFmpegCommand join(List<MediaInfo> films, Path target, VideoEncoder encoder) {
        return Joining.of(films, target, encoder);
    }
}
