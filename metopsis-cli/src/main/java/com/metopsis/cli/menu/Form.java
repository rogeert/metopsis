package com.metopsis.cli.menu;

import java.util.ArrayList;
import java.util.List;

/** Draws the lines of screens with several fields. */
final class Form {

    private static final int LABEL_WIDTH = 12;
    private static final int VALUE_WIDTH = 28;

    /** Notes stay where they are while somebody types. */
    private static final int NOTE_COLUMN = 30;

    /** As much as the longest time needs, with the cursor. */
    private static final int LEAST_ROOM = 13;

    private Form() {}

    static String label(String text) {
        return "   " + Texts.fit(text, LABEL_WIDTH);
    }

    /** A value that the arrow keys change. */
    static Line choice(Menu menu, String label, String value, boolean isSelected) {
        Ink arrows = isSelected ? Ink.RUNNING : Ink.DIM;
        return Line.of(Ink.PLAIN, label)
                .add(arrows, menu.look().symbols().previous() + " ")
                .add(Ink.STRONG, Texts.fit(value, VALUE_WIDTH))
                .add(arrows, menu.look().symbols().next());
    }

    /** A text that the user types, with a note behind it. */
    static Line text(Menu menu, String label, TextField field, boolean isSelected, String note) {
        Line line = Line.of(Ink.PLAIN, label + "  ");
        int room = menu.width() - Math.max(line.width(), NOTE_COLUMN) - note.length() - 4;
        if (room < LEAST_ROOM) {
            // What the user types matters more.
            return text(menu, label, field, isSelected, "");
        }
        if (isSelected) {
            field.addTo(line, room, menu);
        } else {
            line.add(Ink.STRONG, Texts.ending(field.text(), room));
        }
        return line.add(Ink.DIM, " ".repeat(Math.max(3, NOTE_COLUMN - line.width())) + note);
    }

    static <T> T next(List<T> values, T now, int step) {
        return values.get(Math.floorMod(values.indexOf(now) + step, values.size()));
    }

    /** @param isChoice whether the arrow keys change the selected field */
    static List<Hint> hints(Menu menu, boolean isChoice, boolean isStart) {
        List<Hint> hints = new ArrayList<>();
        hints.add(new Hint(menu.look().symbols().upDown(), "move"));
        if (isChoice) {
            hints.add(new Hint(menu.look().symbols().leftRight(), "change"));
        }
        hints.add(new Hint("Enter", isStart ? "start" : "next"));
        hints.add(Hint.BACK);
        return hints;
    }
}
