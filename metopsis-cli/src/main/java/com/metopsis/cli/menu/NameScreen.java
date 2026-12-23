package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Locations;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Another name for the new file. The goal stays. */
final class NameScreen implements Screen {

    /** Letters and digits behind a dot, but not only digits: "Dr. Who" and "Trip 2.5" have no ending. */
    private static final Pattern ENDING = Pattern.compile("\\.(?=\\p{Alnum}*\\p{Alpha})\\p{Alnum}{2,5}$");

    private final Menu menu;
    private final Picked input;
    private final Goal goal;
    private final TextField name;
    private final Screen previous;

    NameScreen(Menu menu, Picked input, Goal goal, String name, Screen previous) {
        this.menu = menu;
        this.input = input;
        this.goal = goal;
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
                Line.of(Ink.DIM, "The name of the new file"), body, Line.empty(),
                List.of(new Hint("Enter", "start"), Hint.BACK));
    }

    @Override
    public void onKey(Key key) {
        if (key == Key.Special.ESCAPE) {
            menu.show(previous);
        } else if (key == Key.Special.ENTER) {
            output(menu, input, name.text(), goal.ending()).ifPresent(
                    output -> new NewJobs(menu).addNamed(input, output, goal.settings()));
        } else {
            name.onKey(key);
        }
    }

    static Optional<String> endingOf(String name) {
        Matcher ending = ENDING.matcher(name);
        return ending.find() ? Optional.of(ending.group()) : Optional.empty();
    }

    /** The file with a typed name, which gets this ending if it has none. Says so if the name can't be used. */
    static Optional<Path> output(Menu menu, Picked input, String typed, String ending) {
        String name = typed.strip();
        try {
            if (!name.isEmpty()) {
                String complete = endingOf(name).isPresent() ? name : name + ending.substring(ending.lastIndexOf('.'));
                return Optional.of(input.outputFolder().resolve(complete).normalize());
            }
        } catch (InvalidPathException e) {
            // Said below.
        }
        menu.sayProblem("A file can't have this name.");
        return Optional.empty();
    }
}
