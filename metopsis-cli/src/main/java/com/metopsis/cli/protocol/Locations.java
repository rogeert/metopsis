package com.metopsis.cli.protocol;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tells addresses from files. */
public final class Locations {

    private static final String ADDRESS_SIGN = "://";

    /** Any other one, such as {@code file} or {@code subfile}, can lead to a file on this computer. */
    private static final Set<String> NETWORK_PROTOCOLS = Set.of(
            "dtls", "ftp", "gopher", "gophers", "http", "https", "ipfs", "ipns", "mms", "mmsh", "mmst", "rtmp",
            "rtmpe", "rtmps", "rtmpt", "rtmpte", "rtmpts", "rtp", "rtsp", "rtsps", "sftp", "srt", "srtp", "tcp",
            "tls", "udp", "udplite");

    /** Letters and digits behind a dot, but not only digits: "Dr. Who" and "Trip 2.5" have no ending. */
    private static final Pattern ENDING = Pattern.compile("\\.(?=\\p{Alnum}*\\p{Alpha})\\p{Alnum}{2,5}$");

    private Locations() {}

    /** The ending of a name with its dot, such as {@code .mkv}; empty if it has none. */
    public static Optional<String> endingOf(String name) {
        Matcher ending = ENDING.matcher(name);
        return ending.find() ? Optional.of(ending.group()) : Optional.empty();
    }

    /** Whether this is an address such as {@code https://example.com/live.m3u8}, not a file. */
    public static boolean isAddress(String location) {
        return location.contains(ADDRESS_SIGN);
    }

    /** Whether this is an address in a network. Any other address would escape all checks for files. */
    public static boolean isNetworkAddress(String location) {
        int end = location.indexOf(ADDRESS_SIGN);
        return end >= 0 && NETWORK_PROTOCOLS.contains(location.substring(0, end).toLowerCase(Locale.ROOT));
    }

    /** The last part of a path or an address, for people. A password in an address is left out. */
    public static String nameOf(String location) {
        String path = location;
        if (isAddress(location)) {
            int query = location.indexOf('?');
            path = query < 0 ? location : location.substring(0, query);
        }
        int end = path.length();
        while (end > 0 && isSeparator(path.charAt(end - 1))) {
            end--;
        }
        int start = end;
        while (start > 0 && !isSeparator(path.charAt(start - 1))) {
            start--;
        }
        if (start == end) {
            return location;
        }
        boolean isHost = isAddress(location) && start == location.indexOf(ADDRESS_SIGN) + ADDRESS_SIGN.length();
        return isHost ? path.substring(Math.max(start, path.lastIndexOf('@') + 1), end) : path.substring(start, end);
    }

    /** Such as "beach.mp4 and 2 more". */
    public static String firstAndMore(String first, int count) {
        int more = count - 1;
        return more == 0 ? first : first + " and " + more + " more";
    }

    private static boolean isSeparator(char c) {
        return c == '/' || c == '\\';
    }
}
