package com.metopsis.cli.menu;

import com.metopsis.cli.client.Times;
import com.metopsis.cli.protocol.Settings;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** Pictures of a film: how many, where, how large, and their name. */
final class PicturesScreen implements Screen {

    private static final String ENDING = ".jpg";
    private static final List<Integer> COUNTS = List.of(1, 5, 10, 20);
    private static final List<Long> WIDTHS = List.of(1280L, 640L, 320L);

    /** Where the library takes the picture if nobody says it. The first pictures are often black. */
    private static final int USUAL_PART = 10;

    private enum Field {
        COUNT("How many"),
        AT("At"),
        SIZE("Size"),
        NAME("File name"),
        START("Start");

        private final String label;

        Field(String label) {
            this.label = label;
        }
    }

    private final Menu menu;
    private final Picked film;
    private final Screen previous;
    private final String ending;
    private final List<Integer> counts;
    private final List<Optional<Long>> widths;
    private final Selection selection = new Selection();
    private final TextField at;
    private final NameField name;
    private boolean isTimeTyped;
    private int count = 1;
    private Optional<Long> width = Optional.empty();

    PicturesScreen(Menu menu, List<Picked> inputs, Optional<Before> before, Screen previous) {
        this.menu = menu;
        this.film = inputs.getFirst();
        this.previous = previous;
        this.ending = before.flatMap(Before::ending).orElse(ENDING);
        Optional<Duration> oldTime = Optional.empty();
        if (before.isPresent() && before.get().settings() instanceof Settings.OnePicture(var time, var maxWidth)) {
            oldTime = time;
            width = maxWidth;
        } else if (before.isPresent()
                && before.get().settings() instanceof Settings.Pictures(int number, var maxWidth)) {
            count = number;
            width = maxWidth;
        }
        this.isTimeTyped = oldTime.isPresent();
        this.at = TextField.suggesting(Times.write(oldTime.orElse(usualTime())));
        this.counts = countsWith(count);
        this.widths = widthsWith(width);
        this.name = new NameField(menu, Before.named(inputs, before));
        update();
    }

    private Duration usualTime() {
        return film.media().length()
                .map(length -> Duration.ofSeconds(length.dividedBy(USUAL_PART).toSeconds())).orElse(Duration.ZERO);
    }

    /** Several can only be spread over a film whose length is known. */
    private List<Integer> countsWith(int old) {
        Stream<Integer> usual = film.media().length().isPresent() ? COUNTS.stream() : Stream.of(1);
        return Stream.concat(usual, Stream.of(old)).distinct().sorted().toList();
    }

    /** Like the film, and those that make it smaller. */
    private List<Optional<Long>> widthsWith(Optional<Long> old) {
        int own = film.media().picture().orElseThrow().width();
        return Stream.concat(
                Stream.of(Optional.<Long>empty()),
                Stream.concat(WIDTHS.stream().filter(smaller -> smaller < own), old.stream())
                        .distinct().sorted(Comparator.reverseOrder()).map(Optional::of)).toList();
    }

    private void update() {
        name.suggest(ending, isOne() ? new Settings.OnePicture(Optional.empty(), Optional.empty())
                : new Settings.Pictures(count, Optional.empty()));
    }

    private boolean isOne() {
        return count == 1;
    }

    private Field field() {
        return Field.values()[selection.index()];
    }

    @Override
    public Page draw() {
        List<Line> body = new ArrayList<>();
        body.add(Line.empty());
        body.add(GoalScreen.inputLine(menu, List.of(film)));
        for (Field field : Field.values()) {
            body.add(Line.empty());
            body.add(line(field, field == field()).selectedIf(field == field()));
        }
        body.add(Line.empty());
        if (!isOne()) {
            body.add(Line.of(Ink.DIM, "   Makes " + count + " files, with numbers behind the name."));
        }
        Result.warnIfHdr(body, List.of(film));
        boolean isChoice = field() == Field.COUNT || field() == Field.SIZE;
        return new Page(
                Line.of(Ink.DIM, "Pictures from it"), body, Line.empty(),
                Form.hints(menu, isChoice, field() == Field.START));
    }

    private Line line(Field field, boolean isSelected) {
        String label = Form.label(field.label);
        return switch (field) {
            case COUNT -> Form.choice(menu, label, isOne() ? "One" : String.valueOf(count), isSelected);
            case AT -> isOne()
                    ? Form.text(menu, label, at, isSelected, Texts.end(film))
                    : Line.of(Ink.DIM, label + "  spread over the whole film");
            case SIZE -> Form.choice(
                    menu, label, width.map(value -> "At most " + value + " wide").orElse("Like the film"), isSelected);
            case NAME -> name.draw(label, isSelected);
            case START -> Line.of(Ink.DONE, label);
        };
    }

    @Override
    public void onKey(Key key) {
        if (selection.onKey(key, Field.values().length)) {
            return;
        }
        if (key == Key.Special.ESCAPE) {
            menu.show(previous);
        } else if (key == Key.Special.ENTER) {
            if (field() == Field.START) {
                start();
            } else {
                selection.onKey(Key.Special.DOWN, Field.values().length);
            }
        } else if (key == Key.Special.LEFT || key == Key.Special.RIGHT) {
            change(key == Key.Special.RIGHT ? 1 : -1);
        } else if (field() == Field.NAME) {
            name.onKey(key);
        } else if (field() == Field.AT && isOne() && at.onKey(key)) {
            isTimeTyped = true;
        }
    }

    private void change(int step) {
        if (field() == Field.COUNT) {
            count = Form.next(counts, count, step);
        } else if (field() == Field.SIZE) {
            width = Form.next(widths, width, step);
        }
        update();
    }

    private void start() {
        if (!isOne()) {
            name.start(new Settings.Pictures(count, width));
            return;
        }
        Optional<Duration> time;
        try {
            time = isTimeTyped && !at.text().isBlank() ? Optional.of(Times.parse(at.text())) : Optional.empty();
        } catch (IllegalArgumentException e) {
            selection.set(Field.AT.ordinal());
            menu.sayProblem(e.getMessage());
            return;
        }
        name.start(new Settings.OnePicture(time, width));
    }
}
