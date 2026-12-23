package com.metopsis.cli.menu;

import com.metopsis.cli.client.Times;
import com.metopsis.cli.protocol.Cut;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Settings;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** A part of a film or a sound file: from when to when, and how it is cut. */
final class PartScreen implements Screen {

    private static final String ADDITION = "-part";

    private enum Field {
        FROM("From"),
        TO("To"),
        HOW("How"),
        ENCODE_ON("Encode on"),
        NAME("File name"),
        START("Start");

        private final String label;

        Field(String label) {
            this.label = label;
        }
    }

    private final Menu menu;
    private final Picked input;
    private final Optional<Before> before;
    private final Screen previous;
    private final List<Field> fields;
    private final List<Cut> cuts;
    private final Selection selection = new Selection();
    private final TextField from;
    private final TextField to;
    private final NameField name;
    private Cut cut = Cut.EXACT;
    private EncodeOn encodeOn = EncodeOn.PROCESSOR;

    PartScreen(Menu menu, List<Picked> inputs, Optional<Before> before, Screen previous) {
        this.menu = menu;
        this.input = inputs.getFirst();
        this.before = before;
        this.previous = previous;
        this.fields = Stream.of(Field.values())
                .filter(field -> field != Field.ENCODE_ON || input.isFilm()).toList();
        this.cuts = input.media().fastCutEnding().isPresent() ? List.of(Cut.values()) : List.of(Cut.EXACT);
        Duration start = Duration.ZERO;
        Optional<Duration> end = Optional.empty();
        if (before.isPresent() && before.get().settings() instanceof Settings.Trim old) {
            start = old.from();
            end = old.to();
            cut = cuts.contains(old.cut()) ? old.cut() : Cut.EXACT;
            encodeOn = old.encodeOn();
        }
        this.from = TextField.suggesting(Times.write(start));
        this.to = TextField.suggesting(end.map(Times::write).orElse(""));
        this.name = new NameField(menu, Before.named(inputs, before));
        update();
    }

    private void update() {
        String addition = before.flatMap(Before::output).isPresent() ? "" : ADDITION;
        name.suggest(addition + ending());
    }

    /** That of the old job, if it was cut in the same way. */
    private String ending() {
        return before.filter(old -> old.settings() instanceof Settings.Trim trim && trim.cut() == cut)
                .flatMap(Before::ending)
                .orElseGet(() -> cut == Cut.FAST
                        ? input.media().fastCutEnding().orElseThrow() : Choices.endingOfPart(input));
    }

    private Field field() {
        return fields.get(selection.index());
    }

    @Override
    public Page draw() {
        List<Line> body = new ArrayList<>();
        body.add(Line.empty());
        body.add(GoalScreen.inputLine(menu, List.of(input)));
        for (Field field : fields) {
            body.add(Line.empty());
            body.add(line(field, field == field()).selectedIf(field == field()));
        }
        body.add(Line.empty());
        if (cut == Cut.FAST) {
            body.add(Line.of(
                    Ink.DIM, "   No loss of quality. It can start a few seconds before the time you typed."));
        } else if (input.isFilm()) {
            Result.warnIfHdr(body, List.of(input));
        }
        Result.warnOfLostSubtitles(body, List.of(input));
        boolean isChoice = field() == Field.HOW || field() == Field.ENCODE_ON;
        return new Page(
                Line.of(Ink.DIM, "Cut out a part"), body, Line.empty(),
                Form.hints(menu, isChoice, field() == Field.START));
    }

    private Line line(Field field, boolean isSelected) {
        String label = Form.label(field.label);
        return switch (field) {
            case FROM -> Form.text(menu, label, from, isSelected, "such as 1:30");
            case TO -> Form.text(
                    menu, label, to, isSelected, to.text().isBlank() ? "empty: until the end" : Texts.end(input));
            case HOW -> Form.choice(menu, label, Choices.describe(cut), isSelected);
            case ENCODE_ON -> cut == Cut.EXACT
                    ? Form.choice(menu, label, Choices.describe(encodeOn), isSelected)
                    : Line.of(Ink.DIM, label + "  nothing is encoded");
            case NAME -> name.draw(label, isSelected);
            case START -> Line.of(Ink.DONE, label);
        };
    }

    @Override
    public void onKey(Key key) {
        if (selection.onKey(key, fields.size())) {
            return;
        }
        if (key == Key.Special.ESCAPE) {
            menu.show(previous);
        } else if (key == Key.Special.ENTER) {
            if (field() == Field.START) {
                start();
            } else {
                selection.onKey(Key.Special.DOWN, fields.size());
            }
        } else if (key == Key.Special.LEFT || key == Key.Special.RIGHT) {
            change(key == Key.Special.RIGHT ? 1 : -1);
        } else {
            switch (field()) {
                case FROM -> from.onKey(key);
                case TO -> to.onKey(key);
                case NAME -> name.onKey(key);
                case HOW, ENCODE_ON, START -> { }
            }
        }
    }

    private void change(int step) {
        if (field() == Field.HOW) {
            cut = Form.next(cuts, cut, step);
        } else if (field() == Field.ENCODE_ON) {
            encodeOn = Form.next(List.of(EncodeOn.values()), encodeOn, step);
        }
        update();
    }

    private void start() {
        Settings part;
        Field wrong = Field.FROM;
        try {
            Duration start = from.text().isBlank() ? Duration.ZERO : Times.parse(from.text());
            boolean isUntilEnd = to.text().isBlank();
            if (start.isZero() && isUntilEnd) {
                throw new IllegalArgumentException("Say where the part starts or ends.");
            }
            wrong = Field.TO;
            Optional<Duration> end = isUntilEnd ? Optional.empty() : Optional.of(Times.parse(to.text()));
            part = new Settings.Trim(start, end, cut, EncodeOn.PROCESSOR).on(encodeOn);
        } catch (IllegalArgumentException e) {
            selection.set(fields.indexOf(wrong));
            menu.sayProblem(e.getMessage());
            return;
        }
        name.start(part);
    }
}
