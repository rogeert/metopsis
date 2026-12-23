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
    private final List<Picked> inputs;
    private final String title;
    private final String ending;
    private final Settings settings;
    private final TextField name;
    private final Screen previous;

    /**
     * @param inputs those of the one job
     * @param title what is done with them
     * @param ending for a name without one
     * @param name the suggestion
     */
    NameScreen(
            Menu menu, List<Picked> inputs, String title, String ending, Settings settings, String name,
            Screen previous) {
        this.menu = menu;
        this.inputs = inputs;
        this.title = title;
        this.ending = ending;
        this.settings = settings;
        this.name = new TextField(name);
        this.previous = previous;
    }

    @Override
    public Page draw() {
        Picked input = inputs.getFirst();
        String inputName = Locations.firstAndMore(
                Texts.shorten(Locations.nameOf(input.location()), menu.width() / 2), inputs.size());
        Line field = Line.of(Ink.PLAIN, "   ");
        name.addTo(field, menu.width() - field.width() - 1, menu);
        List<Line> body = List.of(
                Line.empty(),
                Line.of(Ink.RUNNING, "   " + inputName).add(Ink.DIM, "   " + title),
                Line.empty(),
                field,
                Line.empty(),
                Line.of(Ink.DIM, "   In  " + Texts.shorten(input.outputFolder().toString(), menu.width() - 8)));
        String what = settings instanceof Settings.Streaming ? "folder" : "file";
        return new Page(
                Line.of(Ink.DIM, "The name of the new " + what), body, Line.empty(),
                List.of(new Hint("Enter", "start"), Hint.BACK));
    }

    @Override
    public void onKey(Key key) {
        if (key == Key.Special.ESCAPE) {
            menu.show(previous);
        } else if (key == Key.Special.ENTER) {
            output(menu, inputs.getFirst(), name.text(), ending).ifPresent(
                    output -> new NewJobs(menu).addNamed(inputs, output, settings));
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
