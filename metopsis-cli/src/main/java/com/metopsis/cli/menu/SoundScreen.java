package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Settings;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/** The sound of films in a file of its own. The ending decides the format. */
final class SoundScreen implements Screen {

    private static final int NAME_WIDTH = 7;

    private record Format(String name, String description, String ending) {}

    private static final List<Format> FORMATS = List.of(
            new Format("M4A", "phones, browsers and players", ".m4a"),
            new Format("MP3", "plays everywhere, also in old devices", ".mp3"),
            new Format("FLAC", "nothing more is lost, larger file", ".flac"));

    private final Menu menu;
    private final List<Picked> inputs;
    private final Screen previous;
    private final List<Format> formats;
    private final FreeNames freeNames;
    private final Selection selection = new Selection();

    SoundScreen(Menu menu, List<Picked> inputs, Optional<Before> before, Screen previous) {
        this.menu = menu;
        this.inputs = Before.named(inputs, before);
        this.previous = previous;
        this.formats = formatsFor(before.flatMap(Before::ending));
        this.freeNames = new FreeNames(menu, () -> {});
        before.flatMap(Before::ending).ifPresent(old -> selection.set(
                formats.stream().map(Format::ending).toList().indexOf(old.toLowerCase(Locale.ROOT))));
        if (isOne()) {
            formats.forEach(this::free);
        }
    }

    /** The command can make others, such as Opus. */
    private static List<Format> formatsFor(Optional<String> oldEnding) {
        Optional<String> other = oldEnding
                .map(ending -> ending.toLowerCase(Locale.ROOT))
                .filter(ending -> FORMATS.stream().noneMatch(format -> format.ending().equals(ending)));
        return Stream.concat(
                FORMATS.stream(),
                other.stream().map(ending -> new Format(
                        ending.substring(1).toUpperCase(Locale.ROOT), "like before", ending))).toList();
    }

    private boolean isOne() {
        return inputs.size() == 1;
    }

    private Format format() {
        return formats.get(selection.index());
    }

    private Path free(Format format) {
        return freeNames.of(inputs, format.ending(), new Settings.Audio());
    }

    @Override
    public Page draw() {
        List<Line> body = new ArrayList<>();
        body.add(Line.empty());
        body.add(GoalScreen.inputLine(menu, inputs));
        body.add(Line.empty());
        for (Format format : formats) {
            boolean isSelected = format.equals(format());
            body.add(Line.of(Ink.PLAIN, "   ")
                    .add(isSelected ? Ink.STRONG : Ink.PLAIN, Texts.fit(format.name(), NAME_WIDTH))
                    .add(Ink.DIM, format.description())
                    .selectedIf(isSelected));
        }
        body.add(Line.empty());
        if (isOne()) {
            Result.add(body, menu, inputs.getFirst().output(format().ending()), free(format()));
        } else {
            Result.add(body, menu, "one file next to each original");
        }
        List<Hint> hints = new ArrayList<>();
        hints.add(new Hint(menu.look().symbols().upDown(), "move"));
        hints.add(new Hint("Enter", "start"));
        if (isOne()) {
            hints.add(new Hint("C", "name"));
        }
        hints.add(Hint.BACK);
        return new Page(Line.of(Ink.DIM, "Only the sound"), body, Line.empty(), hints);
    }

    @Override
    public void onKey(Key key) {
        if (selection.onKey(key, formats.size())) {
            return;
        }
        if (key == Key.Special.ESCAPE) {
            menu.show(previous);
        } else if (key == Key.Special.ENTER) {
            new NewJobs(menu).add(inputs, format().ending(), new Settings.Audio());
        } else if (key.isLetter('c') && isOne()) {
            menu.show(new NameScreen(
                    menu, inputs, "Only the sound", format().ending(), new Settings.Audio(),
                    free(format()).getFileName().toString(), this));
        }
    }
}
