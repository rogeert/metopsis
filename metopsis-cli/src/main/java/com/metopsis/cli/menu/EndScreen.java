package com.metopsis.cli.menu;

import java.util.List;

/** Shows that the service is ending. FFmpeg can need half a minute to finish its files. */
final class EndScreen implements Screen {

    private final Menu menu;
    private final int jobs;

    EndScreen(Menu menu, int jobs) {
        this.menu = menu;
        this.jobs = jobs;
    }

    @Override
    public Page draw() {
        String sign = "   " + menu.look().symbols().spinner(menu.frame());
        String text = jobs == 0 ? " Stopping the service ..."
                : jobs == 1 ? " Stopping the job and finishing its file ..."
                : " Stopping " + jobs + " jobs and finishing their files ...";
        List<Line> body = List.of(
                Line.empty(),
                Line.of(Ink.STOPPED, sign).add(Ink.STRONG, text),
                Line.empty(),
                Line.of(Ink.DIM, "     Don't turn the computer off yet."));
        return new Page(Line.empty(), body, Line.empty(), List.of(new Hint("Q", "quit; it goes on by itself")));
    }

    @Override
    public void onKey(Key key) {
        if (key.isLetter('q')) {
            menu.close();
        }
    }
}
