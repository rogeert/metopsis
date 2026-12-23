package com.metopsis.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** What all recipes have in common. */
final class RecipeCommand {

    /** Without it, FFmpeg reports success for a file without a picture, or with nothing in it. */
    private static final String EMPTY_STREAM = "empty_output_stream";

    private RecipeCommand() {}

    /**
     * @param targets the files of the outputs
     * @throws IllegalArgumentException if a target is an input
     */
    static FFmpegCommand of(List<Input> inputs, List<Output> outputs, List<Path> targets) {
        inputs.forEach(input -> input.file().ifPresent(
                file -> targets.forEach(target -> checkIsAnother(file, target))));
        return FFmpegCommand.of(inputs, outputs).option(Flag.STOP_ON.text(), EMPTY_STREAM);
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
    static String nameOf(MediaInfo film) {
        return film.input().file().map(file -> file.getFileName().toString()).orElseGet(() -> film.input().source());
    }
}
