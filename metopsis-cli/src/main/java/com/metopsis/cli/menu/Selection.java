package com.metopsis.cli.menu;

/** Which line of a list is selected. */
final class Selection {

    private static final int PAGE = 10;

    private int index;

    int index() {
        return index;
    }

    void set(int index) {
        this.index = Math.max(0, index);
    }

    /** The first line to show, so that the selected one is visible, near the middle if possible. */
    int firstVisible(int count, int rows) {
        return Math.clamp(index - rows / 2, 0, Math.max(0, count - rows));
    }

    /** Keeps the selection inside a list that may have become shorter. */
    void limit(int count) {
        index = Math.clamp(index, 0, Math.max(0, count - 1));
    }

    /** Moves the selection if this is a key for that. */
    boolean onKey(Key key, int count) {
        int last = Math.max(0, count - 1);
        limit(count);
        switch (key) {
            case Key.Special.UP -> index = index == 0 ? last : index - 1;
            case Key.Special.DOWN -> index = index == last ? 0 : index + 1;
            case Key.Special.PAGE_UP -> index = Math.max(0, index - PAGE);
            case Key.Special.PAGE_DOWN -> index = Math.min(last, index + PAGE);
            default -> {
                return false;
            }
        }
        return true;
    }
}
