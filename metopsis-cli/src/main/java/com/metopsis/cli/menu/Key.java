package com.metopsis.cli.menu;

/** Something the user did on the keyboard. */
sealed interface Key {

    /** Keys without a character. */
    enum Special implements Key {
        UP,
        DOWN,
        LEFT,
        RIGHT,
        PAGE_UP,
        PAGE_DOWN,
        ENTER,
        ESCAPE,
        TAB,
        BACKSPACE,
        /** Ctrl+C, or the end of the input. */
        INTERRUPT
    }

    /** One character. */
    record Typed(String character) implements Key {}

    /** Text that came at once: pasted, or a file that was dragged into the window. */
    record Pasted(String text) implements Key {}

    /** Whether this is the letter, small or large. */
    default boolean isLetter(char letter) {
        return this instanceof Typed(String character) && character.equalsIgnoreCase(String.valueOf(letter));
    }
}
