package com.metopsis.cli.menu;

import java.util.ArrayList;
import java.util.List;

/** All keys, and the commands for scripts. */
final class HelpScreen implements Screen {

    private static final int KEY_WIDTH = 9;
    private static final List<Hint> KEYS = List.of(
            new Hint("Enter", "open, choose or start"),
            new Hint("Esc", "one step back"),
            new Hint("N", "new job"),
            new Hint("S", "stop the selected job"),
            new Hint("R", "run a job again that failed, was stopped or interrupted"),
            new Hint("Q", "close the menu; the jobs go on"));
    private static final List<String> COMMANDS =
            List.of("metopsis start holiday.mkv holiday.mp4", "metopsis trim holiday.mkv beach.mp4 --from 1:30",
                    "metopsis list", "metopsis stop 7", "metopsis --help");

    private final Menu menu;
    private final Screen previous;

    HelpScreen(Menu menu, Screen previous) {
        this.menu = menu;
        this.previous = previous;
    }

    @Override
    public Page draw() {
        List<Line> body = new ArrayList<>();
        body.add(Line.empty());
        for (Hint key : KEYS) {
            body.add(Line.of(Ink.HEADING, "   " + Texts.fit(key.key(), KEY_WIDTH)).add(Ink.PLAIN, key.effect()));
        }
        body.add(Line.empty());
        body.add(Line.of(Ink.STRONG, "   Without the menu, for scripts"));
        COMMANDS.forEach(command -> body.add(Line.of(Ink.DONE, "   " + command)));
        return new Page(Line.of(Ink.DIM, "Help"), body, Line.empty(), List.of(Hint.BACK));
    }

    @Override
    public void onKey(Key key) {
        if (key == Key.Special.ESCAPE || key == Key.Special.ENTER) {
            menu.show(previous);
        }
    }
}
