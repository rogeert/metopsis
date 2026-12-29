package com.metopsis.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Hides logins and tokens in texts that people see or that end up in a log. It can't find every secret.
 *
 * @param known texts of a command line that have a secret, and how to show them
 */
record Secrets(Map<String, String> known) {

    static final String HIDDEN = "***";

    /** Knows no command line, only what addresses look like. */
    static final Secrets NONE = new Secrets(Map.of());

    private static final String ADDRESS_SIGN = "://";

    private static final Pattern QUERY_VALUE = Pattern.compile("=[^&]*");

    /** The value after each of these is secret as a whole. */
    private static final Set<String> SECRET_OPTIONS =
            Set.of("-headers", "-cookies", "-authorization", "-password", "-ftp-password", "-ftp-anonymous-password",
                    "-passphrase", "-secret", "-key", "-key_pem", "-cryptokey", "-decryption_key", "-decryption_keys",
                    "-cenc_decryption_key", "-cenc_decryption_keys", "-encryption_key", "-hls_enc_key",
                    "-srtp_in_params", "-srtp_out_params", "-activation_bytes", "-audible_key",
                    "-hca_lowkey", "-hca_highkey", "-hca_subkey", "-rtmp_conn", "-rtmp_playpath");

    /** An option can be for one stream, such as {@code -password:a:0}. */
    private static final char STREAM_SIGN = ':';

    /** FFmpeg repeats a value that it can't use. */
    private static final Pattern REPEATED_VALUE = Pattern.compile("(Error setting option ("
            + SECRET_OPTIONS.stream().map(option -> option.substring(1)).collect(Collectors.joining("|"))
            + ") to value ).*");

    /** A shorter value is also part of harmless words, which would then be hidden. */
    private static final int SHORTEST_KNOWN = 4;

    /** What a command line has to hide, also where FFmpeg repeats it. */
    static Secrets of(List<String> commandLine) {
        Map<String, String> known = new LinkedHashMap<>();
        List<String> shown = hideInCommandLine(commandLine);
        for (int i = 0; i < shown.size(); i++) {
            String argument = commandLine.get(i);
            if (!argument.equals(shown.get(i)) && argument.length() >= SHORTEST_KNOWN) {
                known.put(argument, shown.get(i));
            }
        }
        return new Secrets(known);
    }

    /** For a line that FFmpeg wrote. */
    String hideInLine(String line) {
        String text = line;
        for (Map.Entry<String, String> secret : known.entrySet()) {
            text = text.replace(secret.getKey(), secret.getValue());
        }
        return hide(REPEATED_VALUE.matcher(text).replaceAll("$1" + Matcher.quoteReplacement(HIDDEN)));
    }

    /**
     * Hides the login of each address, and the values after its first question mark. An address ends at a space, at a
     * {@code "}, or at a {@code '} if there is one before it.
     */
    static String hide(String text) {
        StringBuilder shown = new StringBuilder();
        int copied = 0;
        int end = 0;
        int sign = text.indexOf(ADDRESS_SIGN);
        while (sign >= 0) {
            int host = sign + ADDRESS_SIGN.length();
            if (host > end) {
                end = endOfAddress(text, host, startsWithQuote(text, sign));
            }
            int path = endOfHost(text, host, end);
            int login = endOfLogin(text, host, path);
            if (login > host) {
                shown.append(text, copied, host).append(HIDDEN);
                copied = login;
            }
            int next = text.indexOf(ADDRESS_SIGN, path);
            int query = text.indexOf('?', path, next < 0 ? end : Math.min(next, end));
            if (query >= 0) {
                shown.append(text, copied, query + 1).append(hideValues(text.substring(query + 1, end)));
                copied = end;
                next = text.indexOf(ADDRESS_SIGN, end);
            }
            sign = next;
        }
        return copied == 0 ? text : shown.append(text, copied, text.length()).toString();
    }

    private static boolean startsWithQuote(String text, int sign) {
        int start = sign;
        while (start > 0 && isPartOfProtocol(text.charAt(start - 1))) {
            start--;
        }
        return start > 0 && text.charAt(start - 1) == '\'';
    }

    /** Also for nested ones, such as {@code crypto+https}. */
    private static boolean isPartOfProtocol(char sign) {
        return Character.isLetterOrDigit(sign) || "+-.:".indexOf(sign) >= 0;
    }

    private static int endOfAddress(String text, int from, boolean isQuoted) {
        int end = from;
        while (end < text.length() && !Character.isWhitespace(text.charAt(end)) && text.charAt(end) != '"'
                && !(isQuoted && text.charAt(end) == '\'')) {
            end++;
        }
        return end;
    }

    private static int endOfHost(String text, int from, int end) {
        int host = from;
        while (host < end && "/?#".indexOf(text.charAt(host)) < 0) {
            host++;
        }
        return host;
    }

    /** Up to the last @, because a password can have one too. */
    private static int endOfLogin(String text, int from, int end) {
        int login = end - 1;
        while (login > from && text.charAt(login) != '@') {
            login--;
        }
        return login;
    }

    /** Keeps the names, because they help to find a mistake. */
    private static String hideValues(String query) {
        if (query.isEmpty()) {
            return query;
        }
        return query.contains("=") ? QUERY_VALUE.matcher(query).replaceAll("=" + HIDDEN) : HIDDEN;
    }

    static List<String> hideInCommandLine(List<String> commandLine) {
        List<String> shown = new ArrayList<>();
        boolean isSecret = false;
        for (String argument : commandLine) {
            shown.add(isSecret ? HIDDEN : hide(argument));
            isSecret = isSecretOption(argument);
        }
        return List.copyOf(shown);
    }

    static boolean isSecretOption(String argument) {
        int stream = argument.indexOf(STREAM_SIGN);
        return SECRET_OPTIONS.contains(stream < 0 ? argument : argument.substring(0, stream));
    }
}
