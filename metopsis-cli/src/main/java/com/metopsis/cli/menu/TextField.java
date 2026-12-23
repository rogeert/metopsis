package com.metopsis.cli.menu;

/** Text that the user types. */
final class TextField {

    private static final long BLINK_FRAMES = 8;
    private static final long VISIBLE_FRAMES = 5;

    private String text;

    TextField(String text) {
        this.text = text;
    }

    String text() {
        return text;
    }

    void set(String newText) {
        text = newText;
    }

    /** Changes the text if this is a key for that. */
    boolean onKey(Key key) {
        switch (key) {
            case Key.Typed(String character) -> text += character;
            case Key.Pasted(String pasted) -> text += pasted;
            case Key.Special.BACKSPACE -> text = withoutLast(text);
            default -> {
                return false;
            }
        }
        return true;
    }

    private static String withoutLast(String text) {
        return text.isEmpty() ? text : text.substring(0, text.offsetByCodePoints(text.length(), -1));
    }

    /** The end of the text, with a cursor that blinks. */
    void addTo(Line line, int width, Menu menu) {
        boolean isVisible = !menu.look().moving() || menu.frame() % BLINK_FRAMES < VISIBLE_FRAMES;
        line.add(Ink.STRONG, Texts.ending(text, width - 1))
                .add(Ink.RUNNING, isVisible ? menu.look().symbols().cursor() : " ");
    }
}
