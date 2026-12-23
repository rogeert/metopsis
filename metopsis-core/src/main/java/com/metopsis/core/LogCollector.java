package com.metopsis.core;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Reads FFmpeg's log: keeps the last errors, and notices fatal ones. */
final class LogCollector {

    static final int KEPT_ERRORS = 50;

    private static final Logger LOG = LoggerFactory.getLogger(LogCollector.class);

    /** Such as {@code [error] text} or {@code [h264 @ 0x55f1] [error] text}. FFmpeg writes one or two such prefixes. */
    private static final Pattern LINE = Pattern.compile("(?:\\[[^\\]]*\\] ){0,4}?\\[("
            + Arrays.stream(LogLevel.values()).map(LogLevel::ffmpegName).collect(Collectors.joining("|"))
            + ")\\] ?(.*)");

    // Guarded by this.
    private final Deque<String> errors = new ArrayDeque<>();
    private boolean fatal;
    private LogLevel level = LogLevel.INFO;

    synchronized void line(String line) {
        LOG.debug("{}", line);
        Matcher matcher = LINE.matcher(line);
        String text = line;
        if (matcher.matches()) {
            level = LogLevel.ofFfmpegName(matcher.group(1));
            text = matcher.group(2);
        }
        // A line without a level continues the message before it.
        if (level.isAtLeastAsSevereAs(LogLevel.FATAL)) {
            fatal = true;
        }
        if (level.isAtLeastAsSevereAs(LogLevel.ERROR) && !text.isBlank()) {
            keep(text.strip());
        }
    }

    private void keep(String error) {
        if (errors.size() == KEPT_ERRORS) {
            errors.removeFirst();
        }
        errors.addLast(error);
    }

    synchronized List<String> errors() {
        return List.copyOf(errors);
    }

    synchronized boolean hasFatal() {
        return fatal;
    }
}
