package com.metopsis.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Ready-made commands for what people want most often from a film.
 *
 * <pre>{@code
 * MediaInfo film = ffmpeg.probe(Path.of("holiday.mp4"));
 * ffmpeg.run(Recipes.audioOnly(film, Path.of("holiday.mp3")));
 * }</pre>
 *
 * <p>Each one is a normal command: it can be started, given to a job engine, and told to {@link
 * FFmpegCommand#overwrite()} its files. The ending of the target decides what is made. A target that is also an input is
 * refused, because FFmpeg would destroy it.
 */
public final class Recipes {

    /** Without it, FFmpeg reports success for a file with nothing in it. */
    private static final String EMPTY_OUTPUT = "empty_output";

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
                .orElseThrow(() -> new IllegalArgumentException("There is no sound in " + nameOf(film) + "."));
        return command(List.of(film.input()), List.of(format.put(sound, Output.of(target).map(sound))), target);
    }

    private static FFmpegCommand command(List<Input> inputs, List<Output> outputs, Path target) {
        inputs.forEach(input -> input.file().ifPresent(file -> checkIsAnother(file, target)));
        return FFmpegCommand.of(inputs, outputs).option(Flag.STOP_ON.text(), EMPTY_OUTPUT);
    }

    private static void checkIsAnother(Path input, Path target) {
        if (isSame(input, target)) {
            throw new IllegalArgumentException(
                    "The target is the input itself: " + target + "\nChoose another name, so that it isn't destroyed.");
        }
    }

    /** Also if one file has two names. */
    private static boolean isSame(Path one, Path other) {
        if (one.toAbsolutePath().normalize().equals(other.toAbsolutePath().normalize())) {
            return true;
        }
        try {
            return Files.exists(one) && Files.exists(other) && Files.isSameFile(one, other);
        } catch (IOException e) {
            throw new UncheckedIOException("Can't tell whether these are the same file: " + one + " and " + other, e);
        }
    }

    /** The file name, or the whole address. */
    private static String nameOf(MediaInfo film) {
        return film.input().file().map(file -> file.getFileName().toString()).orElseGet(() -> film.input().source());
    }
}
