package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.Settings;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** Another name for the new file. The goal stays. */
final class NameScreen implements Screen {

    private final Menu menu;
    private final Picked input;
    private final Goal goal;
    private final Settings settings;
    private final TextField name;
    private final Screen previous;

    /** @param settings those of the goal, with what the user chose besides */
    NameScreen(Menu menu, Picked input, Goal goal, Settings settings, String name, Screen previous) {
        this.menu = menu;
        this.input = input;
        this.goal = goal;
        this.settings = settings;
        this.name = new TextField(name);
        this.previous = previous;
    }

    @Override
    public Page draw() {
        String inputName = Texts.shorten(Locations.nameOf(input.location()), menu.width() / 2);
        Line field = Line.of(Ink.PLAIN, "   ");
        name.addTo(field, menu.width() - field.width() - 1, menu);
        List<Line> body = List.of(
                Line.empty(),
                Line.of(Ink.RUNNING, "   " + inputName).add(Ink.DIM, "   " + goal.title()),
                Line.empty(),
                field,
                Line.empty(),
                Line.of(Ink.DIM, "   In  " + Texts.shorten(input.outputFolder().toString(), menu.width() - 8)));
        return new Page(
                Line.of(Ink.DIM, "The name of the new " + (goal.makesFolder() ? "folder" : "file")), body, Line.empty(),
                List.of(new Hint("Enter", "start"), Hint.BACK));
    }

    @Override
    public void onKey(Key key) {
        if (key == Key.Special.ESCAPE) {
            menu.show(previous);
        } else if (key == Key.Special.ENTER) {
            output(menu, input, name.text(), goal.ending()).ifPresent(
                    output -> new NewJobs(menu).addNamed(input, output, settings));
        } else {
            name.onKey(key);
        }
    }

    /** The output with a typed name, which gets the ending of files if it has none. Says so if it can't be used. */
    static Optional<Path> output(Menu menu, Picked input, String typed, String ending) {
        String name = typed.strip();
        try {
            if (!name.isEmpty()) {
                String missing = Locations.endingOf(name).isPresent() ? "" : Locations.endingOf(ending).orElse("");
                return Optional.of(input.outputFolder().resolve(name + missing).normalize());
            }
        } catch (InvalidPathException e) {
            // Said below.
        }
        menu.sayProblem("This name can't be used.");
        return Optional.empty();
    }
}
