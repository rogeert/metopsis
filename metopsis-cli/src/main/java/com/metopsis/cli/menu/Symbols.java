package com.metopsis.cli.menu;

import java.util.List;

/** The signs of the menu, once for terminals with many characters and once for all others. */
public enum Symbols {
    /** Everything the preview shows. */
    RICH(
            List.of("⠋", "⠙", "⠹", "⠸", "⠼", "⠴", "⠦", "⠧", "⠇", "⠏"),
            List.of("▏", "▎", "▍", "▌", "▋", "▊", "▉"),
            List.of("▁", "▂", "▃", "▄", "▅", "▆", "▇", "█"),
            "◆", "█", "━", "▌", "●", "○", "✓", "×", "■", "─", "▏", "↑↓", "←→", "◂", "▸"),
    /** Only characters that every font has. */
    PLAIN(
            List.of("|", "/", "-", "\\"),
            List.of(),
            List.of("_", ".", "-", "=", "+", "*", "#"),
            "*", "#", "-", ">", "*", "o", "+", "x", "#", "-", "_", "Up/Down", "Left/Right", "<", ">");

    private final List<String> spinner;
    private final List<String> partialBlocks;
    private final List<String> levels;
    private final String idle;
    private final String block;
    private final String track;
    private final String marker;
    private final String running;
    private final String waiting;
    private final String done;
    private final String failed;
    private final String stopped;
    private final String rule;
    private final String cursor;
    private final String upDown;
    private final String leftRight;
    private final String previous;
    private final String next;

    Symbols(
            List<String> spinner,
            List<String> partialBlocks,
            List<String> levels,
            String idle,
            String block,
            String track,
            String marker,
            String running,
            String waiting,
            String done,
            String failed,
            String stopped,
            String rule,
            String cursor,
            String upDown,
            String leftRight,
            String previous,
            String next) {
        this.spinner = spinner;
        this.partialBlocks = partialBlocks;
        this.levels = levels;
        this.idle = idle;
        this.block = block;
        this.track = track;
        this.marker = marker;
        this.running = running;
        this.waiting = waiting;
        this.done = done;
        this.failed = failed;
        this.stopped = stopped;
        this.rule = rule;
        this.cursor = cursor;
        this.upDown = upDown;
        this.leftRight = leftRight;
        this.previous = previous;
        this.next = next;
    }

    String spinner(long frame) {
        return spinner.get(Math.floorMod(frame, spinner.size()));
    }

    /** Blocks that fill only a part of their place, from narrow to wide; empty if there are none. */
    List<String> partialBlocks() {
        return partialBlocks;
    }

    /** Signs of growing height, for a small curve. */
    List<String> levels() {
        return levels;
    }

    String idle() {
        return idle;
    }

    String block() {
        return block;
    }

    String track() {
        return track;
    }

    String marker() {
        return marker;
    }

    String running() {
        return running;
    }

    String waiting() {
        return waiting;
    }

    String done() {
        return done;
    }

    String failed() {
        return failed;
    }

    String stopped() {
        return stopped;
    }

    String rule() {
        return rule;
    }

    String cursor() {
        return cursor;
    }

    String upDown() {
        return upDown;
    }

    String leftRight() {
        return leftRight;
    }

    String previous() {
        return previous;
    }

    String next() {
        return next;
    }
}
