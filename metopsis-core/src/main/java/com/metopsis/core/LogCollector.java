package com.metopsis.core;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Reads FFmpeg's log: keeps its beginning, its end and the last errors, and notices fatal ones and signals. */
final class LogCollector {

    static final int KEPT_ERRORS = 50;

    /** These name the inputs, tracks and encoders. */
    static final int KEPT_FIRST_LINES = 100;

    static final int KEPT_LAST_LINES = 400;
    static final int LONGEST_LINE = 1000;

    /** A name of its own, so that users can switch FFmpeg's output on alone. They write it in their settings. */
    private static final String LOGGER = "com.metopsis.ffmpeg";

    /** What FFmpeg says when a signal ends it. The number follows. */
    private static final String SIGNAL = "Exiting normally, received signal ";

    private static final String CUT = "...";

    /** Such as {@code [error] text} or {@code [h264 @ 0x55f1] [error] text}. FFmpeg writes one or two such prefixes. */
    private static final Pattern LINE = Pattern.compile("((?:\\[[^\\]]*\\] ){0,4}?)\\[("
            + Arrays.stream(LogLevel.values()).map(LogLevel::ffmpegName).collect(Collectors.joining("|"))
            + ")\\] ?(.*)");

    private final Secrets secrets;
    private final Logger logger;

    // Guarded by this.
    private final Deque<String> errors = new ArrayDeque<>();
    private final List<LogLine> firstLines = new ArrayList<>();
    private final Deque<LogLine> lastLines = new ArrayDeque<>();
    private long count;
    private boolean fatal;
    private boolean signal;
    private LogLevel level = LogLevel.INFO;

    LogCollector(Secrets secrets) {
        this(secrets, LoggerFactory.getLogger(LOGGER));
    }

    LogCollector(Secrets secrets, Logger logger) {
        this.secrets = secrets;
        this.logger = logger;
    }

    /** For tests. */
    Logger logger() {
        return logger;
    }

    /** Called by one thread only, for each line that FFmpeg writes. */
    void line(String written) {
        String line = secrets.hideInLine(written);
        // Logged without the lock: a logger that hangs must not stop those who ask for the lines.
        if (take(line).isAtLeastAsSevereAs(LogLevel.WARNING)) {
            logger.debug("{}", line);
        } else {
            logger.trace("{}", line);
        }
    }

    private synchronized LogLevel take(String line) {
        Matcher matcher = LINE.matcher(line);
        String component = "";
        String text = line;
        if (matcher.matches()) {
            component = matcher.group(1);
            level = LogLevel.ofFfmpegName(matcher.group(2));
            text = matcher.group(3);
        }
        // A line without a level continues the message before it.
        if (level.isAtLeastAsSevereAs(LogLevel.FATAL)) {
            fatal = true;
        }
        if (text.startsWith(SIGNAL)) {
            signal = true;
        }
        if (text.isBlank()) {
            return level;
        }
        if (level.isAtLeastAsSevereAs(LogLevel.ERROR)) {
            keep(text.strip());
        }
        // Not stripped in front: FFmpeg indents what belongs together.
        keep(new LogLine(++count, Instant.now(), level.shown(), cut(component + text.stripTrailing())));
        return level;
    }

    private void keep(String error) {
        if (errors.size() == KEPT_ERRORS) {
            errors.removeFirst();
        }
        errors.addLast(error);
    }

    private void keep(LogLine line) {
        if (firstLines.size() < KEPT_FIRST_LINES) {
            firstLines.add(line);
            return;
        }
        if (lastLines.size() == KEPT_LAST_LINES) {
            lastLines.removeFirst();
        }
        lastLines.addLast(line);
    }

    private static String cut(String text) {
        if (text.length() <= LONGEST_LINE) {
            return text;
        }
        // Half a character couldn't be saved everywhere.
        int end = Character.isHighSurrogate(text.charAt(LONGEST_LINE - 1)) ? LONGEST_LINE - 1 : LONGEST_LINE;
        return text.substring(0, end) + CUT;
    }

    synchronized List<LogLine> lines() {
        List<LogLine> lines = new ArrayList<>(firstLines);
        lines.addAll(lastLines);
        return List.copyOf(lines);
    }

    synchronized List<String> errors() {
        return List.copyOf(errors);
    }

    synchronized boolean hasFatal() {
        return fatal;
    }

    synchronized boolean hasSignal() {
        return signal;
    }
}
