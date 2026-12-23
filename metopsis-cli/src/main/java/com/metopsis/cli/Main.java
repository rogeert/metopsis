package com.metopsis.cli;

import com.metopsis.cli.command.MetopsisCommand;

/** The program {@code metopsis}. */
public final class Main {

    private Main() {}

    /** Runs a command, or the menu if none is given. */
    public static void main(String[] arguments) {
        System.exit(MetopsisCommand.create().execute(arguments));
    }
}
