package com.metopsis.cli.menu;

import java.util.List;

/** A bar that shows how far a job is. */
final class Bar {

    /** From the beginning to the end of a full bar. */
    private static final int[] COLOURS = {
        0x3FA9F5, 0x41B6EE, 0x44C3E6, 0x48CFDC, 0x50D8CB, 0x5BDCB4, 0x66DD9D, 0x6FDC8C
    };
    private static final int LIGHT = 0xB5F5F0;
    private static final double FULL = 100;

    /** Frames without the light, between two of its runs. */
    private static final int LIGHT_PAUSE = 12;

    /** How wide the light is that runs if the length is unknown. */
    private static final int RUNNER = 5;

    private Bar() {}

    static Line of(double percent, int width, long frame, Look look) {
        Symbols symbols = look.symbols();
        List<String> parts = look.hasShades() ? symbols.partialFills() : symbols.partialBlocks();
        int steps = parts.size() + 1;
        int filled = Math.toIntExact(Math.round(Math.clamp(percent, 0, FULL) / FULL * width * steps));
        int blocks = filled / steps;
        int part = filled % steps;
        Line line = Line.empty();
        for (int i = 0; i < blocks; i++) {
            boolean isLight = look.moving() && i == frame % (width + LIGHT_PAUSE);
            line.add(Ink.RUNNING, fill(look), isLight ? LIGHT : colour(i, width));
        }
        if (part > 0) {
            line.add(Ink.RUNNING, parts.get(part - 1), colour(blocks, width));
        }
        return line.add(Ink.LINE, symbols.track().repeat(width - blocks - (part > 0 ? 1 : 0)));
    }

    /** For a job whose length is unknown: a light that runs from side to side. */
    static Line unknown(int width, long frame, Look look) {
        int room = Math.max(1, width - RUNNER);
        int position = 0;
        if (look.moving()) {
            int step = Math.toIntExact(frame % (2L * room));
            position = step < room ? step : 2 * room - step;
        }
        Symbols symbols = look.symbols();
        return Line.of(Ink.LINE, symbols.track().repeat(position))
                .add(Ink.RUNNING, fill(look).repeat(Math.min(RUNNER, width)))
                .add(Ink.LINE, symbols.track().repeat(Math.max(0, width - RUNNER - position)));
    }

    private static String fill(Look look) {
        return look.hasShades() ? look.symbols().fill() : look.symbols().block();
    }

    private static int colour(int position, int width) {
        return COLOURS[Math.min(COLOURS.length - 1, position * COLOURS.length / width)];
    }
}
