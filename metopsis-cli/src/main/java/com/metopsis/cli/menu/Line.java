package com.metopsis.cli.menu;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import org.jline.utils.AttributedString;
import org.jline.utils.AttributedStringBuilder;
import org.jline.utils.AttributedStyle;

/** One line on the screen, built piece by piece. */
final class Line {

    private final List<Piece> pieces = new ArrayList<>();
    private boolean selected;

    private record Piece(String text, Ink ink, OptionalInt rgb) {}

    static Line empty() {
        return new Line();
    }

    static Line of(Ink ink, String text) {
        return new Line().add(ink, text);
    }

    Line add(Ink ink, String text) {
        pieces.add(new Piece(text, ink, OptionalInt.empty()));
        return this;
    }

    /** Text in a colour of its own. Without colours it looks like {@code ink}. */
    Line add(Ink ink, String text, int rgb) {
        pieces.add(new Piece(text, ink, OptionalInt.of(rgb)));
        return this;
    }

    Line addAll(Line other) {
        pieces.addAll(other.pieces);
        return this;
    }

    /** Marks this as the line that Enter works on. */
    Line selectedIf(boolean condition) {
        selected = condition;
        return this;
    }

    int width() {
        return pieces.stream().mapToInt(piece -> Texts.width(piece.text())).sum();
    }

    String text() {
        return String.join("", pieces.stream().map(Piece::text).toList());
    }

    /**
     * The line for the terminal, at most {@code width} columns wide.
     *
     * @param quietColour for text that matters less; empty if it must look like ordinary text
     */
    AttributedString render(Look look, int width, OptionalInt quietColour) {
        boolean shaded = selected && look.hasShades();
        AttributedStringBuilder builder = new AttributedStringBuilder();
        for (Piece piece : pieces) {
            builder.styled(styleOf(piece, look, shaded, quietColour), piece.text());
        }
        if (shaded && builder.columnLength() < width) {
            builder.styled(Ink.PLAIN.selectedStyle(), " ".repeat(width - builder.columnLength()));
        }
        AttributedString line = builder.toAttributedString();
        if (selected) {
            Piece running = new Piece("", Ink.RUNNING, OptionalInt.empty());
            AttributedStyle marker = styleOf(running, look, shaded, quietColour);
            line = AttributedString.join(
                    AttributedString.EMPTY,
                    new AttributedString(look.symbols().marker(), marker),
                    line.columnSubSequence(1, Integer.MAX_VALUE));
        }
        return line.columnLength() > width ? line.columnSubSequence(0, width) : line;
    }

    private static AttributedStyle styleOf(Piece piece, Look look, boolean shaded, OptionalInt quietColour) {
        if (!look.colour()) {
            return piece.ink().colourlessStyle();
        }
        if (piece.ink() == Ink.DIM && !shaded && quietColour.isPresent()) {
            return AttributedStyle.DEFAULT.foregroundRgb(quietColour.getAsInt());
        }
        AttributedStyle style = shaded ? piece.ink().selectedStyle() : piece.ink().style();
        return piece.rgb().isPresent() ? style.foregroundRgb(piece.rgb().getAsInt()) : style;
    }
}
