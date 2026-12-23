package com.metopsis.cli.menu;

/** A key that works now, and what it does. */
record Hint(String key, String effect) {

    static final Hint BACK = new Hint("Esc", "back");
}
