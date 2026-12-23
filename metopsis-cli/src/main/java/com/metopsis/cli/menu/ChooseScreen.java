package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Picture, quality, sound and name, one by one. */
final class ChooseScreen implements Screen {

    private static final int LABEL_WIDTH = 12;
    private static final int VALUE_WIDTH = 28;
    private static final List<Quality> QUALITIES = List.of(Quality.NORMAL, Quality.HIGH, Quality.SMALL);

    private enum Field {
        PICTURE("Picture"),
        QUALITY("Quality"),
        ENCODE_ON("Encode on"),
        SOUND("Sound"),
        NAME("File name"),
        START("Start");

        private final String label;

        Field(String label) {
            this.label = label;
        }
    }

    private final Menu menu;
    private final List<Picked> inputs;
    private final Screen previous;
    private final Selection selection = new Selection();
    private final TextField name = new TextField("");
    private final Optional<Before> before;
    private final Map<Path, String> freeNames = new HashMap<>();
    private final Set<Path> askedFor = new HashSet<>();
    private boolean isNamed;
    private Picture picture;
    private Quality quality = Quality.NORMAL;
    private EncodeOn encodeOn;
    private Sound sound = Sound.AAC;
    private PictureSize size = PictureSize.ORIGINAL;

    ChooseScreen(Menu menu, List<Picked> inputs, Optional<Before> before, EncodeOn encodeOn, Screen previous) {
        this.menu = menu;
        this.inputs = Before.named(inputs, before);
        this.previous = previous;
        this.encodeOn = encodeOn;
        this.picture = Choices.pictures(inputs).getFirst();
        this.before = before.filter(old -> old.settings() instanceof Settings.Codecs);
        if (before.isPresent() && before.get().settings() instanceof Settings.Codecs codecs) {
            picture = codecs.picture();
            quality = codecs.quality();
            sound = codecs.sound();
            size = codecs.size();
        }
        update();
    }

    /** That of the old job, unless it was only for sound and this is a film now, or the other way round. */
    private String ending() {
        return before.filter(old -> old.settings() instanceof Settings.Codecs codecs
                        && (codecs.picture() == Picture.NONE) == (picture == Picture.NONE))
                .flatMap(Before::ending)
                .orElse(Choices.usualEnding(picture));
    }

    /** Shows the name the file will really get. */
    private void suggestName() {
        Picked input = inputs.getFirst();
        Path wanted = input.output(ending());
        name.set(Optional.ofNullable(freeNames.get(wanted)).orElse(wanted.getFileName().toString()));
        if (askedFor.add(wanted)) {
            Request.FreeName request = new Request.FreeName(
                    List.of(input.location()), wanted.toString(), new Settings.Codecs(picture, quality, size, sound));
            menu.askIfPossible(request, answer -> {
                freeNames.put(wanted, Locations.nameOf(answer.output()));
                update();
            });
        }
    }

    private Field field() {
        return Field.values()[selection.index()];
    }

    /** Keeps the sound and the suggested name in step with the picture. */
    private void update() {
        if (!Choices.pictures(inputs).contains(picture)) {
            picture = Choices.pictures(inputs).getFirst();
        }
        if (!isNamed && inputs.size() == 1) {
            suggestName();
        }
        List<Sound> sounds = sounds();
        if (!sounds.contains(sound)) {
            sound = sounds.getFirst();
        }
    }

    private List<Sound> sounds() {
        String fileName = inputs.size() == 1 ? name.text() : ending();
        return Choices.sounds(inputs, picture, fileName);
    }

    @Override
    public Page draw() {
        List<Line> body = new ArrayList<>();
        body.add(Line.empty());
        body.add(GoalScreen.inputLine(menu, inputs));
        for (Field field : Field.values()) {
            body.add(Line.empty());
            body.add(line(field).selectedIf(field == field()));
        }
        return new Page(Line.of(Ink.DIM, "Your own settings"), body, Line.empty(), hints());
    }

    private Line line(Field field) {
        String label = "   " + Texts.fit(field.label, LABEL_WIDTH);
        return switch (field) {
            case PICTURE -> choice(label, Choices.describe(picture), field);
            case QUALITY -> ifEncoded(label, Choices.describe(quality), field);
            case ENCODE_ON -> ifEncoded(label, Choices.describe(encodeOn), field);
            case SOUND -> choice(label, Choices.describe(sound), field);
            case NAME -> nameLine(label);
            case START -> Line.of(Ink.DONE, "   " + field.label);
        };
    }

    private Line ifEncoded(String label, String value, Field field) {
        return picture.isEncoded()
                ? choice(label, value, field) : Line.of(Ink.DIM, label + "  only for H.264 and H.265");
    }

    private Line choice(String label, String value, Field field) {
        Ink arrows = field == field() ? Ink.RUNNING : Ink.DIM;
        return Line.of(Ink.PLAIN, label)
                .add(arrows, menu.look().symbols().previous() + " ")
                .add(Ink.STRONG, Texts.fit(value, VALUE_WIDTH))
                .add(arrows, menu.look().symbols().next());
    }

    private Line nameLine(String label) {
        Line line = Line.of(Ink.PLAIN, label + "  ");
        if (inputs.size() > 1) {
            return line.add(Ink.DIM, "one file next to each original");
        }
        int room = menu.width() - line.width() - 1;
        if (field() == Field.NAME) {
            name.addTo(line, room, menu);
            return line;
        }
        return line.add(Ink.STRONG, Texts.ending(name.text(), room));
    }

    private List<Hint> hints() {
        List<Hint> hints = new ArrayList<>();
        hints.add(new Hint(menu.look().symbols().upDown(), "move"));
        if (field() != Field.NAME && field() != Field.START) {
            hints.add(new Hint(menu.look().symbols().leftRight(), "change"));
        }
        hints.add(new Hint("Enter", field() == Field.START ? "start" : "next"));
        hints.add(Hint.BACK);
        return hints;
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
        } else if (field() == Field.NAME && inputs.size() == 1 && name.onKey(key)) {
            isNamed = true;
            update();
        }
    }

    private void change(int step) {
        switch (field()) {
            case PICTURE -> picture = next(Choices.pictures(inputs), picture, step);
            case QUALITY -> quality = next(QUALITIES, quality, step);
            case ENCODE_ON -> encodeOn = next(List.of(EncodeOn.values()), encodeOn, step);
            case SOUND -> sound = next(sounds(), sound, step);
            case NAME, START -> {
                return;
            }
        }
        update();
    }

    private static <T> T next(List<T> values, T now, int step) {
        return values.get(Math.floorMod(values.indexOf(now) + step, values.size()));
    }

    private void start() {
        Settings settings = new Settings.Codecs(picture, quality, size, sound).on(encodeOn);
        String ending = ending();
        if (isNamed) {
            Picked input = inputs.getFirst();
            NameScreen.output(menu, input, name.text(), ending)
                    .ifPresent(output -> new NewJobs(menu).addNamed(input, output, settings));
        } else {
            new NewJobs(menu).add(inputs, ending, settings);
        }
    }
}
