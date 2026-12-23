package com.metopsis.cli.menu;

import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.jline.utils.ColorPalette;
import org.jline.utils.Colors;

/**
 * The colours of ordinary text in a terminal, as it reports them itself.
 *
 * @param foreground red, green and blue, with eight bits each
 * @param background the same
 */
record TerminalColours(int foreground, int background) {

    /** The least that counts as readable (WCAG 2, level AA). */
    static final double READABLE = 4.5;

    /** What quiet text should have, where the terminal can show exactly this colour. */
    private static final double COMFORTABLE = 5.5;

    /** Asks a terminal for both colours. The answers come among the keys, if at all. */
    static final String QUESTION = "\033]10;?\033\\\033]11;?\033\\";

    private static final Pattern FOREGROUND = answerTo(10);
    private static final Pattern BACKGROUND = answerTo(11);

    private static final int MANY_COLOURS = 256;
    private static final int MIX_STEPS = 100;

    private static Pattern answerTo(int question) {
        String part = "([0-9a-fA-F]{2})[0-9a-fA-F]{0,2}";
        return Pattern.compile("(?<!\\d)" + question + ";rgb:" + part + "/" + part + "/" + part);
    }

    /** Takes both colours from the answers; empty as long as one is missing. */
    static Optional<TerminalColours> in(String answers) {
        Matcher foreground = FOREGROUND.matcher(answers);
        Matcher background = BACKGROUND.matcher(answers);
        return foreground.find() && background.find()
                ? Optional.of(new TerminalColours(colourOf(foreground), colourOf(background)))
                : Optional.empty();
    }

    private static int colourOf(Matcher answer) {
        return Integer.parseInt(answer.group(1) + answer.group(2) + answer.group(3), 16);
    }

    /**
     * Ordinary text, moved as far towards the background as it stays readable. Empty if a theme has too little contrast
     * itself; then its own colour is the best there is.
     */
    OptionalInt quiet() {
        return IntStream.iterate(MIX_STEPS - 1, step -> step > 0, step -> step - 1)
                .map(step -> mix((double) step / MIX_STEPS))
                .filter(mixed -> contrast(mixed, background) >= COMFORTABLE)
                .filter(mixed -> contrast(rounded(mixed), background) >= READABLE)
                .findFirst();
    }

    /** What a terminal with 256 colours shows. */
    static int rounded(int colour) {
        int index = Colors.roundRgbColor(colour >> 16 & 0xFF, colour >> 8 & 0xFF, colour & 0xFF, MANY_COLOURS);
        return ColorPalette.DEFAULT.getColor(index);
    }

    private int mix(double part) {
        int mixed = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int from = foreground >> shift & 0xFF;
            int to = background >> shift & 0xFF;
            mixed |= Math.toIntExact(Math.round(from + (to - from) * part)) << shift;
        }
        return mixed;
    }

    /** From 1, not to be told apart, to 21, black on white; as WCAG 2 defines it. */
    static double contrast(int one, int other) {
        double first = luminance(one);
        double second = luminance(other);
        return (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
    }

    private static double luminance(int colour) {
        return 0.2126 * linear(colour >> 16 & 0xFF)
                + 0.7152 * linear(colour >> 8 & 0xFF)
                + 0.0722 * linear(colour & 0xFF);
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }
}
