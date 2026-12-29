package com.metopsis.core;

import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.Charset;
import org.junit.jupiter.api.condition.OS;

/** What some tests need from the system. Without it they are skipped, and say why. */
final class TestSystem {

    private static final String LETTERS = "ü 你 ☃";

    private TestSystem() {}

    /** Windows always can. */
    static void requireNamesWithAnyLetters() {
        assumeTrue(OS.WINDOWS.isCurrentOs()
                        || Charset.forName(System.getProperty("sun.jnu.encoding")).newEncoder().canEncode(LETTERS),
                "needs file names with any letters: set LC_ALL=C.UTF-8 before the build");
    }

    /** An administrator may write everywhere. */
    static void requireOrdinaryUser() {
        assumeFalse(System.getProperty("user.name").equals("root"), "needs an ordinary user, not root");
    }
}
