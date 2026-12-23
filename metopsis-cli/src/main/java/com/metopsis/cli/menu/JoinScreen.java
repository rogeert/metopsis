package com.metopsis.cli.menu;

import com.metopsis.cli.client.LengthOptions;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.MediaSummary;
import com.metopsis.cli.protocol.Settings;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** Several films in one: their order and the name. */
final class JoinScreen implements Screen {

    private static final String ENDING = "-joined.mp4";
    private static final int NUMBER_WIDTH = 4;
    private static final int LENGTH_WIDTH = 10;
    private static final int FRAME_WIDTH = 14;
    private static final int SOUND_WIDTH = 9;

    /** All lines but those of the films. */
    private static final int OTHER_LINES = 10;

    private final Menu menu;
    private final List<Picked> films;
    private final Optional<Before> before;
    private final Screen previous;
    private final FreeNames freeNames;
    private final Selection selection = new Selection();
    private EncodeOn encodeOn;

    JoinScreen(Menu menu, List<Picked> inputs, Optional<Before> before, Screen previous) {
        this.menu = menu;
        this.films = new ArrayList<>(inputs);
        this.before = before;
        this.previous = previous;
        this.freeNames = new FreeNames(menu, () -> {});
        this.encodeOn = before.map(old -> old.settings().encodeOn()).orElse(EncodeOn.PROCESSOR);
        free();
    }

    /** The first film gives the new one its name, unless an old job had another. */
    private List<Picked> named() {
        return Before.named(films, before);
    }

    private String ending() {
        boolean hasOldName = before.flatMap(Before::output).isPresent();
        return hasOldName ? before.flatMap(Before::ending).orElse("") : ENDING;
    }

    private Settings settings() {
        return new Settings.Join(encodeOn);
    }

    private Path free() {
        return freeNames.of(named(), ending(), new Settings.Join(EncodeOn.PROCESSOR));
    }

    @Override
    public Page draw() {
        List<Line> body = new ArrayList<>();
        body.add(Line.empty());
        int rows = Math.max(2, menu.bodyRows() - OTHER_LINES);
        int first = selection.firstVisible(films.size(), rows);
        for (int i = first; i < Math.min(films.size(), first + rows); i++) {
            body.add(filmLine(i).selectedIf(i == selection.index()));
        }
        body.add(Line.empty());
        Result.add(body, menu, named().getFirst().output(ending()), free());
        MediaSummary.Frame frame = films.getFirst().media().picture().orElseThrow();
        String size = sizeOf(frame) + " like the first one";
        body.add(Result.note(length().map(all -> Texts.position(all) + " long, " + size).orElse(size)));
        boolean haveOneSize = films.stream()
                .map(film -> film.media().picture().orElseThrow())
                .allMatch(other -> other.width() == frame.width() && other.height() == frame.height());
        if (!haveOneSize) {
            body.add(Result.note("Others get black bars if needed."));
        }
        if (encodeOn == EncodeOn.GRAPHICS_CARD) {
            body.add(Result.onGraphicsCard());
        }
        Result.warnOfLostSubtitles(body, films);
        Result.warnIfHdr(body, films);
        return new Page(Line.of(Ink.DIM, "Join into one film"), body, Line.empty(), hints());
    }

    private Optional<Duration> length() {
        return LengthOptions.lengthOfResult(settings(), films.stream().map(Picked::media).toList());
    }

    private static String sizeOf(MediaSummary.Frame frame) {
        return frame.width() + "x" + frame.height();
    }

    private Line filmLine(int index) {
        Picked film = films.get(index);
        int room = menu.width() - 3 - NUMBER_WIDTH - LENGTH_WIDTH - FRAME_WIDTH - SOUND_WIDTH - 1;
        String length = film.media().length().map(Texts::position).orElse("");
        return Line.of(Ink.DIM, "   " + Texts.fit(String.valueOf(index + 1), NUMBER_WIDTH))
                .add(Ink.STRONG, Texts.fit(Locations.nameOf(film.location()), room))
                .add(Ink.PLAIN, " ".repeat(LENGTH_WIDTH - length.length()) + length)
                .add(Ink.DIM, "   " + Texts.fit(sizeOf(film.media().picture().orElseThrow()), FRAME_WIDTH - 3))
                .add(Ink.WAITING, film.hasSound() ? "" : " no sound");
    }

    private List<Hint> hints() {
        return List.of(
                new Hint(menu.look().symbols().upDown(), "move"),
                new Hint("U D", "order"),
                new Hint("Enter", "start"),
                new Hint("C", "name"),
                new Hint("G", encodeOn == EncodeOn.PROCESSOR ? "card on" : "card off"),
                Hint.BACK);
    }

    @Override
    public void onKey(Key key) {
        if (selection.onKey(key, films.size())) {
            return;
        }
        if (key == Key.Special.ESCAPE) {
            menu.show(previous);
        } else if (key == Key.Special.ENTER) {
            new NewJobs(menu).addJoined(named(), ending(), settings());
        } else if (key.isLetter('u')) {
            move(-1);
        } else if (key.isLetter('d')) {
            move(1);
        } else if (key.isLetter('c')) {
            menu.show(new NameScreen(
                    menu, named(), "Join into one film", ending(), settings(), free().getFileName().toString(), this));
        } else if (key.isLetter('g')) {
            encodeOn = encodeOn == EncodeOn.PROCESSOR ? EncodeOn.GRAPHICS_CARD : EncodeOn.PROCESSOR;
        }
    }

    /** Moves the selected film, not beyond the ends. */
    private void move(int step) {
        int now = selection.index();
        int next = Math.clamp(now + step, 0, films.size() - 1);
        Collections.swap(films, now, next);
        selection.set(next);
        free();
    }
}
