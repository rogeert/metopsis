package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Settings;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** FFmpeg's own options, for people who know them. */
final class OptionsScreen implements Screen {

    private static final String COMMAND = "   ffmpeg -i ... ";
    private static final String FILM_ENDING = ".mp4";
    private static final String SOUND_ENDING = ".m4a";

    private final Menu menu;
    private final List<Picked> inputs;
    private final Screen previous;
    private final String ending;
    private final boolean hasOldName;
    private final TextField options;
    private final TextField name;
    private final Selection selection = new Selection();

    OptionsScreen(Menu menu, List<Picked> inputs, Optional<Before> before, Screen previous) {
        this.menu = menu;
        this.inputs = Before.named(inputs, before);
        this.hasOldName = before.flatMap(Before::output).isPresent();
        this.previous = previous;
        this.options = new TextField(before.map(Before::settings)
                .filter(Settings.Options.class::isInstance)
                .map(settings -> OptionLine.join(((Settings.Options) settings).arguments()))
                .orElse(""));
        this.ending = before.flatMap(Before::ending)
                .orElse(inputs.stream().allMatch(Picked::isFilm) ? FILM_ENDING : SOUND_ENDING);
        this.name = new TextField("");
    }

    private boolean hasName() {
        return inputs.size() == 1;
    }

    @Override
    public Page draw() {
        List<Line> body = new ArrayList<>();
        body.add(Line.empty());
        body.add(GoalScreen.inputLine(menu, inputs));
        body.add(Line.empty());
        body.add(field(COMMAND, options, 0));
        body.add(Line.empty());
        if (hasName()) {
            Line line = field("   File name     ", name, 1);
            if (name.text().isEmpty()) {
                line.add(Ink.DIM, hasOldName
                        ? "like before: " + Texts.shorten(inputs.getFirst().outputName() + ending, menu.width() / 2)
                        : "like the input, with " + ending);
            }
            body.add(line);
        } else {
            body.add(Line.of(Ink.DIM, "   Makes one " + ending + " file next to each original"));
        }
        body.add(Line.empty());
        body.add(Line.of(Ink.DIM, "   For example: -c:v libx264 -crf 20 -vf scale=1280:-2 -c:a copy"));
        body.add(Line.of(Ink.DIM, "   Spaces separate the options. Use full paths for other files."));
        List<Hint> hints = new ArrayList<>();
        if (hasName()) {
            hints.add(new Hint(menu.look().symbols().upDown(), "move"));
        }
        hints.add(new Hint("Enter", "start"));
        hints.add(Hint.BACK);
        return new Page(Line.of(Ink.DIM, "FFmpeg options"), body, Line.empty(), hints);
    }

    private Line field(String label, TextField field, int index) {
        boolean isSelected = selection.index() == index;
        Line line = Line.of(Ink.DIM, label);
        int room = menu.width() - label.length() - 1;
        if (isSelected) {
            field.addTo(line, room, menu);
        } else {
            line.add(Ink.STRONG, Texts.ending(field.text(), room));
        }
        return line.selectedIf(isSelected && hasName());
    }

    @Override
    public void onKey(Key key) {
        if (key == Key.Special.ESCAPE) {
            menu.show(previous);
        } else if (key == Key.Special.ENTER) {
            start();
        } else if (!hasName() || !selection.onKey(key, 2)) {
            (selection.index() == 0 ? options : name).onKey(key);
        }
    }

    private void start() {
        List<String> arguments;
        try {
            arguments = OptionLine.split(options.text());
        } catch (IllegalArgumentException e) {
            menu.sayProblem(e.getMessage());
            return;
        }
        Settings settings = new Settings.Options(arguments);
        if (hasName() && !name.text().isBlank()) {
            Picked input = inputs.getFirst();
            NameScreen.output(menu, input, name.text(), ending)
                    .ifPresent(output -> new NewJobs(menu).addNamed(inputs, output, settings));
        } else {
            new NewJobs(menu).add(inputs, ending, settings);
        }
    }
}
