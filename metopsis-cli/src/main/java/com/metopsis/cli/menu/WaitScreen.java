package com.metopsis.cli.menu;

import java.util.List;

/** Keeps a screen visible until an answer has come. Its keys don't work meanwhile, so nothing can be started twice. */
final class WaitScreen implements Screen {

    private final Menu menu;
    private final Screen previous;
    private final String text;
    private final boolean canLeave;

    /** With {@code canLeave}, Esc goes back. Whoever waits must then ignore the answer. */
    WaitScreen(Menu menu, Screen previous, String text, boolean canLeave) {
        this.menu = menu;
        this.previous = previous;
        this.text = text;
        this.canLeave = canLeave;
    }

    @Override
    public Page draw() {
        Page page = previous.draw();
        Line message = Line.of(Ink.RUNNING, " " + menu.look().symbols().spinner(menu.frame()))
                .add(Ink.STRONG, " " + text);
        return new Page(page.corner(), page.body(), message, canLeave ? List.of(Hint.BACK) : List.of());
    }

    @Override
    public void onKey(Key key) {
        if (canLeave && key == Key.Special.ESCAPE) {
            menu.show(previous);
        }
    }
}
