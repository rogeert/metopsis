package com.metopsis.cli.menu;

import java.util.List;

/** Shows for a moment while the service starts. */
final class StartScreen implements Screen {

    private final Menu menu;

    StartScreen(Menu menu) {
        this.menu = menu;
    }

    @Override
    public Page draw() {
        String sign = menu.look().symbols().spinner(menu.frame());
        List<Line> body = List.of(
                Line.empty(), Line.of(Ink.RUNNING, "   " + sign).add(Ink.STRONG, " Starting the service ..."));
        return new Page(Line.empty(), body, Line.empty(), List.of(new Hint("Q", "quit")));
    }

    @Override
    public void onKey(Key key) {
        if (key.isLetter('q') || key == Key.Special.ESCAPE) {
            menu.close();
        }
    }
}
