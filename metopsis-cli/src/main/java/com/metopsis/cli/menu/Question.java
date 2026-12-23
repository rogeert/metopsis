package com.metopsis.cli.menu;

import java.util.function.BooleanSupplier;

/**
 * Something to confirm. Only the key Y does it.
 *
 * @param yes what Y does, in words
 * @param no what N does, in words
 * @param isOpen whether there is still something to decide; otherwise the question goes away
 */
record Question(String text, String yes, String no, Runnable action, BooleanSupplier isOpen) {}
