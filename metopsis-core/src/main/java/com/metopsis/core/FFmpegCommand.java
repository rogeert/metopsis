package com.metopsis.core;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Everything FFmpeg needs to know for one run: inputs, outputs and their settings.
 *
 * <p>Commands are immutable, so they can be kept, shared and run again. Building one starts nothing. An existing output
 * file is kept, and the run fails, unless {@link #overwrite()} is called.
 */
public final class FFmpegCommand implements FFmpegTask {

    private static final List<String> FIXED_ARGUMENTS = List.of(
            Flag.HIDE_BANNER.text(),
            Flag.NO_STATS.text(),
            Flag.LOG_LEVEL.text(),
            LogLevel.WARNING.argument(),
            Flag.PROGRESS.text(),
            Arguments.STANDARD_OUTPUT);

    private final boolean overwrite;
    private final List<String> options;
    private final List<String> inputsAndOutputs;

    private FFmpegCommand(boolean overwrite, List<String> options, List<String> inputsAndOutputs) {
        this.overwrite = overwrite;
        this.options = options;
        this.inputsAndOutputs = inputsAndOutputs;
    }

    /**
     * A command with one input.
     *
     * @throws IllegalArgumentException if settings of an output don't fit together
     */
    public static FFmpegCommand of(Input input, Output output, Output... moreOutputs) {
        return of(List.of(input), Stream.concat(Stream.of(output), Stream.of(moreOutputs)).toList());
    }

    /**
     * A command with any number of inputs and outputs, at least one of each.
     *
     * @throws IllegalArgumentException if settings of an output don't fit together
     */
    public static FFmpegCommand of(List<Input> inputs, List<Output> outputs) {
        if (inputs.isEmpty() || outputs.isEmpty()) {
            throw new IllegalArgumentException("A command needs at least one input and one output.");
        }
        List<String> arguments = new ArrayList<>();
        inputs.forEach(input -> arguments.addAll(input.arguments()));
        outputs.forEach(output -> arguments.addAll(output.arguments(inputs.size())));
        return new FFmpegCommand(false, List.of(), List.copyOf(arguments));
    }

    /**
     * A command from FFmpeg's own arguments, one element each, without {@code ffmpeg} itself. This is the escape hatch
     * for what the other methods can't express.
     *
     * @throws IllegalArgumentException for arguments that Metopsis sets itself, such as {@code -y}
     */
    public static FFmpegCommand raw(String... arguments) {
        List<String> list = List.of(arguments);
        if (list.isEmpty()) {
            throw new IllegalArgumentException("A raw command needs at least one argument.");
        }
        for (int i = 0; i < list.size(); i++) {
            Arguments.rejectReserved(list.get(i));
            if (Arguments.isStandardStream(list.get(i)) && !isNullOutput(list, i)) {
                throw Arguments.standardStreamRejected(list.get(i));
            }
        }
        return new FFmpegCommand(false, List.of(), list);
    }

    /** The only accepted use: {@code -f null -} decodes the inputs and writes nothing. */
    private static boolean isNullOutput(List<String> arguments, int index) {
        List<String> nullOutput = List.of(Flag.FORMAT.text(), Arguments.NULL_FORMAT, Arguments.STANDARD_STREAM);
        int start = index + 1 - nullOutput.size();
        return start >= 0 && arguments.subList(start, index + 1).equals(nullOutput);
    }

    /** Replaces output files that already exist. */
    public FFmpegCommand overwrite() {
        return new FFmpegCommand(true, options, inputsAndOutputs);
    }

    /**
     * Adds a global FFmpeg option, such as {@code -filter_complex}. This is the escape hatch for what has no method
     * here. FFmpeg applies an option that isn't global to the first input.
     *
     * @param name the option with its dash
     * @param values its values; none for a switch
     */
    public FFmpegCommand option(String name, String... values) {
        return new FFmpegCommand(overwrite, Arguments.withOption(options, name, values), inputsAndOutputs);
    }

    /** All arguments in order, as FFmpeg gets them, without the executable. */
    public List<String> arguments() {
        List<String> arguments = new ArrayList<>(FIXED_ARGUMENTS);
        arguments.add((overwrite ? Flag.REPLACE_OUTPUT : Flag.KEEP_OUTPUT).text());
        arguments.addAll(options);
        arguments.addAll(inputsAndOutputs);
        return List.copyOf(arguments);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof FFmpegCommand command && arguments().equals(command.arguments());
    }

    @Override
    public int hashCode() {
        return arguments().hashCode();
    }

    /** The arguments, separated by spaces. For reading only: they aren't quoted for a shell. */
    @Override
    public String toString() {
        return String.join(" ", arguments());
    }
}
