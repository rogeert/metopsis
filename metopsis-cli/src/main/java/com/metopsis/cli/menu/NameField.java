package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Settings;
import java.util.List;

/** The name of the new file, in screens with several fields. Until the user types one, it is a suggestion. */
final class NameField {

    private final Menu menu;
    private final List<Picked> inputs;
    private final FreeNames freeNames;
    private final TextField name = new TextField("");
    private boolean isTyped;
    private String ending = "";

    /** What the last suggestion was for. */
    private Settings settings = Goal.EVERYWHERE.settings();

    NameField(Menu menu, List<Picked> inputs) {
        this.menu = menu;
        this.inputs = inputs;
        this.freeNames = new FreeNames(menu, this::suggest);
    }

    /** Suggests a free name for one file. */
    void suggest(String newEnding) {
        suggest(newEnding, Goal.EVERYWHERE.settings());
    }

    /** @param newSettings what is made; only the number of files matters */
    void suggest(String newEnding, Settings newSettings) {
        ending = newEnding;
        settings = newSettings;
        suggest();
    }

    private void suggest() {
        if (!isTyped && isOne()) {
            name.set(freeNames.of(inputs, ending, settings).getFileName().toString());
        }
    }

    private boolean isOne() {
        return inputs.size() == 1;
    }

    /** The name, or only the ending if there are several files. */
    String text() {
        return isOne() ? name.text() : ending;
    }

    boolean onKey(Key key) {
        if (!isOne() || !name.onKey(key)) {
            return false;
        }
        isTyped = true;
        return true;
    }

    Line draw(String label, boolean isSelected) {
        Line line = Line.of(Ink.PLAIN, label + "  ");
        if (!isOne()) {
            return line.add(Ink.DIM, "one file next to each original");
        }
        int room = menu.width() - line.width() - 1;
        if (isSelected) {
            name.addTo(line, room, menu);
            return line;
        }
        return line.add(Ink.STRONG, Texts.ending(name.text(), room));
    }

    /** Adds the job. A file that exists is only replaced after a question, and only if the user typed its name. */
    void start(Settings chosen) {
        if (isTyped) {
            NameScreen.output(menu, inputs.getFirst(), name.text(), ending)
                    .ifPresent(output -> new NewJobs(menu).addNamed(inputs, output, chosen));
        } else {
            new NewJobs(menu).add(inputs, ending, chosen);
        }
    }
}
