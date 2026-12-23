package com.metopsis.core;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** Reads what a file shall be from its name. */
final class FileEnding {

    private FileEnding() {}

    /** @param ending with its dot, in small letters */
    static boolean is(String ending, Path file) {
        String name = String.valueOf(file.getFileName()).toLowerCase(Locale.ROOT);
        return name.endsWith(ending) && name.length() > ending.length();
    }

    /** @param what what should be made, such as "a picture" */
    static IllegalArgumentException unknown(String what, List<String> endings, Path file) {
        String last = endings.getLast();
        return new IllegalArgumentException("The name of " + what + " must end in "
                + String.join(", ", endings.subList(0, endings.size() - 1)) + " or " + last + ", but this one is \""
                + file.getFileName() + "\".");
    }
}
