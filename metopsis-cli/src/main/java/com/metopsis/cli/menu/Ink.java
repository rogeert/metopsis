package com.metopsis.cli.menu;

import org.jline.utils.AttributedStyle;

/**
 * What a piece of text means, and so how it looks. Ordinary lines use the colours of the terminal's own theme, which
 * fit its background. The selected line has a background of its own, so its colours are fixed.
 */
enum Ink {
    PLAIN(AttributedStyle.DEFAULT, Rgb.LIGHT),
    STRONG(AttributedStyle.BOLD, Rgb.WHITE),
    /** Text that matters less. {@link TerminalColours#quiet()} makes it quieter if possible. */
    DIM(AttributedStyle.DEFAULT, Rgb.GREY),
    /** Lines, not text: on some backgrounds this can hardly be seen. */
    LINE(AttributedStyle.DEFAULT.foreground(AttributedStyle.BRIGHT + AttributedStyle.BLACK), Rgb.DARK),
    HEADING(AttributedStyle.BOLD.foreground(AttributedStyle.BLUE), Rgb.BLUE),
    RUNNING(AttributedStyle.DEFAULT.foreground(AttributedStyle.CYAN), Rgb.CYAN),
    WAITING(AttributedStyle.DEFAULT.foreground(AttributedStyle.YELLOW), Rgb.YELLOW),
    DONE(AttributedStyle.DEFAULT.foreground(AttributedStyle.GREEN), Rgb.GREEN),
    FAILED(AttributedStyle.DEFAULT.foreground(AttributedStyle.RED), Rgb.RED),
    STOPPED(AttributedStyle.DEFAULT.foreground(AttributedStyle.MAGENTA), Rgb.VIOLET),
    KEY(AttributedStyle.INVERSE, Rgb.LIGHT);

    private final AttributedStyle style;
    private final int selectedColour;

    Ink(AttributedStyle style, int selectedColour) {
        this.style = style;
        this.selectedColour = selectedColour;
    }

    AttributedStyle style() {
        return style;
    }

    AttributedStyle selectedStyle() {
        AttributedStyle weight = this == STRONG ? AttributedStyle.BOLD : AttributedStyle.DEFAULT;
        return weight.foregroundRgb(selectedColour).backgroundRgb(Rgb.SELECTION);
    }

    /** The same without colours. */
    AttributedStyle colourlessStyle() {
        return switch (this) {
            case STRONG, HEADING -> AttributedStyle.BOLD;
            case KEY -> AttributedStyle.INVERSE;
            default -> AttributedStyle.DEFAULT;
        };
    }

    /** Fixed colours. */
    static final class Rgb {
        static final int SELECTION = 0x263449;
        static final int WHITE = 0xFFFFFF;
        static final int LIGHT = 0xD5D9E0;
        static final int GREY = 0x9AA3B2;
        static final int DARK = 0x6C6C6C;
        static final int BLUE = 0x7DB4FF;
        static final int CYAN = 0x4FD6E8;
        static final int GREEN = 0x6FDC8C;
        static final int RED = 0xFF7B7B;
        static final int YELLOW = 0xF2C94C;
        static final int VIOLET = 0xD59BFF;

        private Rgb() {}
    }
}
