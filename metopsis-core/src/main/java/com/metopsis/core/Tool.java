package com.metopsis.core;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The two programs that Metopsis runs. */
enum Tool {
    FFMPEG,
    FFPROBE;

    /** Such as {@code ffmpeg version 9.1 Copyright (c) ...}. */
    private final Pattern versionLine = Pattern.compile(toolName() + " version (\\S+)");

    String toolName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The version in the first line of what the tool says about itself. */
    Optional<String> versionIn(String answer) {
        Matcher firstLine = versionLine.matcher(answer);
        return firstLine.lookingAt() ? Optional.of(firstLine.group(1)) : Optional.empty();
    }

    String fileName() {
        return WindowsArguments.isWindows() ? toolName() + WindowsArguments.EXECUTABLE_EXTENSION : toolName();
    }
}
