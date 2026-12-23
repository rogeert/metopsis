package com.metopsis.cli.menu;

/**
 * How the menu may look in this terminal.
 *
 * @param symbols the signs it can show
 * @param colour whether to use colours
 * @param moving whether things may move by themselves
 */
public record Look(Symbols symbols, boolean colour, boolean moving) {}
