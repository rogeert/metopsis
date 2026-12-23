package com.metopsis.core;

import java.util.Comparator;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The number of an FFmpeg release. */
record Version(int major, int minor) implements Comparable<Version> {

    /** Such as {@code 9.1-essentials_build}, {@code n7.1.1} or {@code 6.1.1-3ubuntu5}, not {@code 2024-12-19-git}. */
    private static final Pattern RELEASE = Pattern.compile("n?(\\d{1,4})\\.(\\d{1,4})(?!\\d).*");

    /** Empty for a build that isn't a release, such as a nightly one. */
    static Optional<Version> parse(String text) {
        Matcher matcher = RELEASE.matcher(text);
        return matcher.matches()
                ? Optional.of(new Version(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2))))
                : Optional.empty();
    }

    @Override
    public int compareTo(Version other) {
        return Comparator.comparingInt(Version::major).thenComparingInt(Version::minor).compare(this, other);
    }

    @Override
    public String toString() {
        return major + "." + minor;
    }
}
