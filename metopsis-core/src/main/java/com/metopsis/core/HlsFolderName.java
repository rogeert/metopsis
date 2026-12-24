package com.metopsis.core;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** What a folder inside an HLS package may be called: a relative path with {@code /}, such as {@code audio/en}. */
final class HlsFolderName {

    static final String SEPARATOR = "/";

    /** Leaves room for the folder of the package in the 260 characters that many Windows programs can handle. */
    private static final int LONGEST = 100;

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9-]+(\\.+[A-Za-z0-9-]+)*");

    /** Also with an ending, such as {@code nul.txt}. */
    private static final Pattern RESERVED_BY_WINDOWS =
            Pattern.compile("(con|prn|aux|nul|com[0-9]|lpt[0-9])(\\..*)?", Pattern.CASE_INSENSITIVE);

    private HlsFolderName() {}

    /** Why a folder can't be used, as the end of a sentence that begins with its name; empty if it can. */
    static Optional<String> problemWith(String folder) {
        if (folder.length() > LONGEST) {
            return Optional.of("can't be used, because there are more than " + LONGEST + " characters. Choose shorter"
                    + " names.");
        }
        String[] names = folder.split(SEPARATOR, -1);
        if (!Arrays.stream(names).allMatch(NAME.asMatchPredicate())) {
            return Optional.of("can't be used. Names can have the letters a to z, digits, \"-\" and \".\", may not start"
                    + " or end with \".\", and are separated by one \"/\".");
        }
        if (HlsLayout.isReserved(names[0].toLowerCase(Locale.ROOT))) {
            return Optional.of("can't be used, because \"" + names[0] + "\" is something else in a package. Choose another"
                    + " name.");
        }
        return Arrays.stream(names).filter(HlsFolderName::isReserved).findFirst().map(name ->
                "can't be used, because Windows reserves the name \"" + name + "\". Choose another.");
    }

    static boolean isReserved(String name) {
        return RESERVED_BY_WINDOWS.matcher(name).matches();
    }
}
