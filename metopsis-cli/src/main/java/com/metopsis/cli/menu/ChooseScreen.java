package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Picture, quality, sound and name, one by one. */
final class ChooseScreen implements Screen {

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
    private final NameField name;
    private final Optional<Before> before;
    private Picture picture;
    private Quality quality = Quality.NORMAL;
    private EncodeOn encodeOn;
    private Sound sound = Sound.AAC;
    private PictureSize size = PictureSize.ORIGINAL;

    ChooseScreen(Menu menu, List<Picked> inputs, Optional<Before> before, EncodeOn encodeOn, Screen previous) {
        this.menu = menu;
        this.inputs = Before.named(inputs, before);
        this.previous = previous;
        this.name = new NameField(menu, this.inputs);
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

    private Field field() {
        return Field.values()[selection.index()];
    }

    /** Keeps the sound and the suggested name in step with the picture. */
    private void update() {
        if (!Choices.pictures(inputs).contains(picture)) {
            picture = Choices.pictures(inputs).getFirst();
        }
        name.suggest(ending());
        List<Sound> sounds = sounds();
        if (!sounds.contains(sound)) {
            sound = sounds.getFirst();
        }
    }

    private List<Sound> sounds() {
        return Choices.sounds(inputs, picture, name.text());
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
        String label = Form.label(field.label);
        return switch (field) {
            case PICTURE -> choice(label, Choices.describe(picture), field);
            case QUALITY -> ifEncoded(label, Choices.describe(quality), field);
            case ENCODE_ON -> ifEncoded(label, Choices.describe(encodeOn), field);
            case SOUND -> choice(label, Choices.describe(sound), field);
            case NAME -> name.draw(label, field == field());
            case START -> Line.of(Ink.DONE, "   " + field.label);
        };
    }

    private Line ifEncoded(String label, String value, Field field) {
        return picture.isEncoded()
                ? choice(label, value, field) : Line.of(Ink.DIM, label + "  only for H.264 and H.265");
    }

    private Line choice(String label, String value, Field field) {
        return Form.choice(menu, label, value, field == field());
    }

    private List<Hint> hints() {
        return Form.hints(menu, field() != Field.NAME && field() != Field.START, field() == Field.START);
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
        } else if (field() == Field.NAME && name.onKey(key)) {
            update();
        }
    }

    private void change(int step) {
        switch (field()) {
            case PICTURE -> picture = Form.next(Choices.pictures(inputs), picture, step);
            case QUALITY -> quality = Form.next(QUALITIES, quality, step);
            case ENCODE_ON -> encodeOn = Form.next(List.of(EncodeOn.values()), encodeOn, step);
            case SOUND -> sound = Form.next(sounds(), sound, step);
            case NAME, START -> {
                return;
            }
        }
        update();
    }

    private void start() {
        name.start(new Settings.Codecs(picture, quality, size, sound).on(encodeOn));
    }
}
