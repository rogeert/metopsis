package com.metopsis.core;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Everything FFmpeg needs to know for one run: inputs, outputs and their settings.
 *
 * <p>Commands are immutable, so they can be kept, shared and run again. Building one starts nothing. If an output
 * exists, the run fails before anything is written, unless {@link #overwrite()} is called. That includes every number
 * of a name such as {@code s-%03d.png}. {@link #existingOutputs()} says what isn't protected.
 */
public final class FFmpegCommand implements FFmpegTask {

    private static final List<String> FIXED_ARGUMENTS = List.of(
            Flag.HIDE_BANNER.text(),
            Flag.NO_STATS.text(),
            Flag.LOG_LEVEL.text(),
            LogLevel.INFO.argument(),
            Flag.PROGRESS.text(),
            Arguments.STANDARD_OUTPUT);

    private final boolean overwrite;
    private final boolean deletesOutputOnFailure;
    private final List<String> options;
    private final List<String> inputsAndOutputs;

    /** The outputs in there. More than there are if raw arguments can be read in several ways. */
    private final List<PossibleOutput> outputs;

    private final boolean choosesSubtitles;
    private final Optional<Duration> expectedLength;

    private FFmpegCommand(
            boolean overwrite, boolean deletesOutputOnFailure, List<String> options, List<String> inputsAndOutputs,
            List<PossibleOutput> outputs, boolean choosesSubtitles, Optional<Duration> expectedLength) {
        this.overwrite = overwrite;
        this.deletesOutputOnFailure = deletesOutputOnFailure;
        this.options = options;
        this.inputsAndOutputs = inputsAndOutputs;
        this.outputs = outputs;
        this.choosesSubtitles = choosesSubtitles;
        this.expectedLength = expectedLength;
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
        List<List<String>> perOutput = outputs.stream().map(output -> output.arguments(inputs.size())).toList();
        perOutput.forEach(arguments::addAll);
        return new FFmpegCommand(
                false, false, optionsFor(outputs), List.copyOf(arguments),
                perOutput.stream().map(PossibleOutput::of).toList(),
                outputs.stream().anyMatch(Output::choosesSubtitles) || Expected.choosesSubtitles(arguments),
                Optional.empty());
    }

    /** FFmpeg opens a graphics card for all outputs together. */
    private static List<String> optionsFor(List<Output> outputs) {
        List<String> cards = outputs.stream().map(Output::device).flatMap(Optional::stream).distinct().toList();
        if (cards.size() > 1) {
            throw new IllegalArgumentException("One command can't encode on several graphics cards, such as "
                    + String.join(" and ", cards) + ". Run a command for each.");
        }
        return cards.stream().flatMap(card -> Stream.of(Flag.VAAPI_CARD.text(), card)).toList();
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
        return new FFmpegCommand(false, false, List.of(), list, RawOutputs.in(list),
                Expected.choosesSubtitles(list), Optional.empty());
    }

    /** The only accepted use: {@code -f null -} decodes the inputs and writes nothing. */
    private static boolean isNullOutput(List<String> arguments, int index) {
        List<String> nullOutput = List.of(Flag.FORMAT.text(), Arguments.NULL_FORMAT, Arguments.STANDARD_STREAM);
        int start = index + 1 - nullOutput.size();
        return start >= 0 && arguments.subList(start, index + 1).equals(nullOutput);
    }

    /**
     * Replaces output files that already exist. Nothing else is deleted: if an earlier run made more numbered files
     * than this one, the rest of them stays.
     */
    public FFmpegCommand overwrite() {
        return new FFmpegCommand(true, deletesOutputOnFailure, options, inputsAndOutputs, outputs, choosesSubtitles,
                expectedLength);
    }

    @Override
    public FFmpegCommand deleteOutputOnFailure() {
        return new FFmpegCommand(overwrite, true, options, inputsAndOutputs, outputs, choosesSubtitles,
                expectedLength);
    }

    /**
     * Adds a global FFmpeg option, such as {@code -filter_complex}. This is the escape hatch for what has no method
     * here. FFmpeg applies an option that isn't global to the first input.
     *
     * @param name the option with its dash
     * @param values its values; none for a switch
     */
    public FFmpegCommand option(String name, String... values) {
        return new FFmpegCommand(
                overwrite, deletesOutputOnFailure, Arguments.withOption(options, name, values), inputsAndOutputs,
                outputs, choosesSubtitles, expectedLength);
    }

    /**
     * Tells how much this command will write, so that {@link Progress#percent()} and {@link Progress#timeLeft()} work.
     * It changes nothing else: to write less, use {@link Output#duration} or {@link Input#duration}. The {@link
     * Recipes} know their length already.
     *
     * <p>FFmpeg 7 and 8 report the time of the stream that is furthest behind. So both stay empty there if the command
     * chooses subtitles, or takes a whole input with {@code -map 0}. If a stream ends early, or FFmpeg chooses
     * subtitles by itself, as for Matroska, the percentage is too low.
     *
     * @param length usually {@link MediaInfo#duration()}
     * @throws IllegalArgumentException if it isn't above zero
     */
    public FFmpegCommand expectedLength(Duration length) {
        if (!length.isPositive()) {
            throw new IllegalArgumentException("The expected length must be above zero, but is " + length + ".");
        }
        return expectedLength(Optional.of(length));
    }

    FFmpegCommand expectedLength(Optional<Duration> length) {
        return new FFmpegCommand(overwrite, deletesOutputOnFailure, options, inputsAndOutputs, outputs,
                choosesSubtitles, length);
    }

    /** Whether it is certain, or likely in raw arguments, that subtitles were chosen. */
    boolean choosesSubtitles() {
        return choosesSubtitles;
    }

    Optional<Duration> expectedLength() {
        return expectedLength;
    }

    boolean overwrites() {
        return overwrite;
    }

    boolean deletesOutputOnFailure() {
        return deletesOutputOnFailure;
    }

    /** The outputs that FFmpeg makes only if there is no such file. */
    List<Path> protectedOutputs() {
        return PossibleOutput.protectedByFFmpeg(outputs);
    }

    /**
     * The output files that exist now, whether {@link #overwrite()} was called or not. Without it, a run fails if there
     * are any.
     *
     * <p>For a numbered name, such as {@code s-%03d.png}, these are all files of the series from its first number on.
     * FFmpeg may replace only some of them. Lower numbers than {@code -start_number} don't count.
     *
     * <p>FFmpeg can replace other files without asking, and they aren't in this list: segments and other files that
     * formats such as {@code hls} and {@code dash} name themselves, the targets of {@code tee}, names made from the
     * time with {@code -strftime}, and files that other options or filters write, such as logs. Give such a run a
     * folder of its own. For HLS, {@link HlsPackage} protects the whole folder. A file that is made after the check can
     * be replaced too.
     *
     * <p>Use at most 19 digits, as in {@code %019d}. FFmpeg 6.1.1 cuts longer numbers off, so its files replace each
     * other, and an existing file with such a cut name isn't in this list. FFmpeg 9.1 does it right.
     *
     * <p>In a {@link #raw} command, an output directly after an option that Metopsis doesn't know may be the value of
     * that option. A single file can then be missing here, but FFmpeg itself keeps it. A numbered name is found if it
     * has an ending. To be sure, write another option with its value in between, such as {@code -c copy}.
     *
     * @throws java.io.UncheckedIOException if a folder can't be listed
     */
    public List<Path> existingOutputs() {
        return PossibleOutput.existing(outputs);
    }

    /** All arguments in order, as FFmpeg gets them, without the executable. */
    @Override
    public List<String> arguments() {
        List<String> arguments = new ArrayList<>(FIXED_ARGUMENTS);
        arguments.add((overwrite ? Flag.REPLACE_OUTPUT : Flag.KEEP_OUTPUT).text());
        arguments.addAll(options);
        arguments.addAll(inputsAndOutputs);
        return List.copyOf(arguments);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof FFmpegCommand command
                && deletesOutputOnFailure == command.deletesOutputOnFailure
                && expectedLength.equals(command.expectedLength) && arguments().equals(command.arguments());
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
