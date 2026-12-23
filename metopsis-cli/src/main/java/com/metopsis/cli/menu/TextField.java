package com.metopsis.cli.menu;

/** Text that the user types. */
final class TextField {

    private static final long BLINK_FRAMES = 8;
    private static final long VISIBLE_FRAMES = 5;

    private String text;

    /** Whether the next character takes the place of the whole text. */
    private boolean isReplaceable;

    TextField(String text) {
        this.text = text;
    }

    /** With a value that the first typed character replaces. Backspace changes it instead. */
    static TextField suggesting(String text) {
        TextField field = new TextField(text);
        field.isReplaceable = true;
        return field;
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
            case Key.Typed(String character) -> text = kept() + character;
            case Key.Pasted(String pasted) -> text = kept() + pasted;
            case Key.Special.BACKSPACE -> text = withoutLast(text);
            default -> {
                return false;
            }
        }
        isReplaceable = false;
        return true;
    }

    private String kept() {
        return isReplaceable ? "" : text;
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
