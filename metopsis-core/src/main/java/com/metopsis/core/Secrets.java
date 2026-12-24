package com.metopsis.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Hides logins and tokens in texts that people see or that end up in a log. It can't find every secret. */
final class Secrets {

    static final String HIDDEN = "***";

    private static final String ADDRESS_SIGN = "://";

    /** Up to the last @, because a password can have one too. */
    private static final Pattern LOGIN = Pattern.compile("(://)[^/?#\\s'\"]*@");

    /** Everything after the first question mark of an address. */
    private static final Pattern QUERY = Pattern.compile("(://[^?\\s'\"]*\\?)([^\\s'\"]+)");

    private static final Pattern QUERY_VALUE = Pattern.compile("=[^&]*");

    /** The value after each of these is secret as a whole. */
    private static final Set<String> SECRET_OPTIONS =
            Set.of("-headers", "-cookies", "-decryption_key", "-encryption_key", "-passphrase");

    private Secrets() {}

    static String hide(String text) {
        if (!text.contains(ADDRESS_SIGN)) {
            return text;
        }
        String withoutLogins = LOGIN.matcher(text).replaceAll("$1" + HIDDEN + "@");
        return QUERY.matcher(withoutLogins)
                .replaceAll(match -> Matcher.quoteReplacement(match.group(1) + hideValues(match.group(2))));
    }

    /** Keeps the names, because they help to find a mistake. */
    private static String hideValues(String query) {
        return query.contains("=") ? QUERY_VALUE.matcher(query).replaceAll("=" + HIDDEN) : HIDDEN;
    }

    static List<String> hideInCommandLine(List<String> commandLine) {
        List<String> shown = new ArrayList<>();
        boolean isSecret = false;
        for (String argument : commandLine) {
            shown.add(isSecret ? HIDDEN : hide(argument));
            isSecret = SECRET_OPTIONS.contains(argument);
        }
        return List.copyOf(shown);
    }
}
