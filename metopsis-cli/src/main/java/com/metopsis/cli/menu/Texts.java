package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Writer;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jline.utils.AttributedString;

/** Puts names, times and sizes into words that fit. */
public final class Texts {

    private static final String ELLIPSIS = "...";
    private static final String REPLACEMENT = "?";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter DAY_AND_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final int MINUTE = 60;
    private static final int HOUR = 60 * MINUTE;
    private static final double KILO = 1000;
    private static final double MANY = 100;

    private Texts() {}

    static int width(String text) {
        return new AttributedString(text).columnLength();
    }

    /** Without characters that would confuse the terminal or hide what a name really is. */
    public static String clean(String text) {
        StringBuilder result = new StringBuilder();
        text.codePoints().forEach(c -> {
            int type = Character.getType(c);
            boolean isUnsafe = type == Character.CONTROL
                    || type == Character.FORMAT
                    || type == Character.SURROGATE
                    || type == Character.UNASSIGNED
                    || type == Character.LINE_SEPARATOR
                    || type == Character.PARAGRAPH_SEPARATOR;
            if (isUnsafe) {
                result.append(REPLACEMENT);
            } else {
                result.appendCodePoint(c);
            }
        });
        return result.toString();
    }

    /** Clean text that is exactly {@code width} columns wide. Too long text loses its middle, not its ending. */
    static String fit(String text, int width) {
        String shortened = shorten(text, width);
        return shortened + " ".repeat(width - width(shortened));
    }

    /** Clean text that is at most {@code width} columns wide. */
    static String shorten(String text, int width) {
        AttributedString whole = new AttributedString(clean(text));
        int length = whole.columnLength();
        if (length <= width) {
            return whole.toString();
        }
        int kept = Math.max(0, width - ELLIPSIS.length());
        int end = kept / 2;
        String result = whole.columnSubSequence(0, kept - end) + ELLIPSIS
                + whole.columnSubSequence(length - end, length);
        return new AttributedString(result).columnSubSequence(0, width).toString();
    }

    /** Clean text in lines that are at most {@code width} columns wide, broken between words. */
    static List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<>();
        String line = "";
        for (String word : clean(text).split(" ")) {
            String longer = line.isEmpty() ? word : line + " " + word;
            if (width(longer) <= width) {
                line = longer;
            } else {
                if (!line.isEmpty()) {
                    lines.add(line);
                }
                line = shorten(word, width);
            }
        }
        lines.add(line);
        return lines;
    }

    /** The end of a clean text, for text that is being typed. */
    static String ending(String text, int width) {
        AttributedString whole = new AttributedString(clean(text));
        int length = whole.columnLength();
        return length <= width ? whole.toString() : whole.columnSubSequence(length - width, length).toString();
    }

    /** Such as {@code 9 s}, {@code 6 min} or {@code 1 h 24 min}. */
    public static String duration(Duration duration) {
        long seconds = Math.max(1, Math.ceilDiv(duration.toMillis(), 1000));
        if (seconds < MINUTE) {
            return seconds + " s";
        }
        long minutes = Math.ceilDiv(seconds, MINUTE);
        long hours = minutes / MINUTE;
        long rest = minutes % MINUTE;
        if (hours == 0) {
            return minutes + " min";
        }
        return hours + " h" + (rest == 0 ? "" : " " + rest + " min");
    }

    /** Such as {@code 0:45}, {@code 52:11} or {@code 1:24:10}. */
    static String position(Duration duration) {
        long seconds = duration.toSeconds();
        long minutes = seconds % HOUR / MINUTE;
        return seconds < HOUR
                ? String.format(Locale.ROOT, "%d:%02d", minutes, seconds % MINUTE)
                : String.format(Locale.ROOT, "%d:%02d:%02d", seconds / HOUR, minutes, seconds % MINUTE);
    }

    /** Such as "the film ends at 52:11"; empty if nobody knows when. */
    static String end(Picked input) {
        return input.media().length()
                .map(length -> "the " + (input.isFilm() ? "film" : "sound") + " ends at " + position(length))
                .orElse("");
    }

    /** Such as {@code 940 MB} or {@code 6.8 GB}. */
    public static String size(long bytes) {
        double value = bytes;
        String unit = "B";
        for (String larger : new String[] {"KB", "MB", "GB", "TB"}) {
            // Rounded, because it would otherwise say "1000 KB" for almost a megabyte.
            if (Math.round(value) < KILO) {
                break;
            }
            value /= KILO;
            unit = larger;
        }
        boolean isWhole = value >= MANY || unit.equals("B");
        return String.format(Locale.ROOT, isWhole ? "%.0f %s" : "%.1f %s", value, unit);
    }

    /** Such as {@code 14:40}. */
    public static String time(Instant instant, ZoneId zone) {
        return TIME.format(instant.atZone(zone));
    }

    /** Such as {@code today}, {@code yesterday}, {@code 19 Dec} or {@code 4 May 2024}. */
    public static String day(Instant instant, ZonedDateTime now) {
        LocalDate day = instant.atZone(now.getZone()).toLocalDate();
        LocalDate today = now.toLocalDate();
        if (day.equals(today)) {
            return "today";
        }
        if (day.equals(today.minusDays(1))) {
            return "yesterday";
        }
        return (day.getYear() == today.getYear() ? DAY : DAY_AND_YEAR).format(day);
    }

    /** Why jobs stay in the list although it was cleared. */
    public static String keptJobs(int jobs) {
        return (jobs == 1 ? "1 interrupted job stays" : jobs + " interrupted jobs stay")
                + " until FFmpeg has finished writing.";
    }

    /** What an interrupted job left. */
    public static String interruption(Writer writer, boolean isFolder) {
        String left = isFolder ? "The folder can't be played." : "The file may be incomplete.";
        return switch (writer) {
            case Writer.Process(long id) -> "The service ended, but FFmpeg is still writing the "
                    + (isFolder ? "folder" : "file") + ": process " + id + ". Metopsis leaves it alone. "
                    + (isFolder ? "The folder can't be played, even when it is done."
                            : "Wait for it before you use the file.");
            case Writer.Unknown() -> "The service ended before the job did. " + left
                    + " FFmpeg may still be writing it: check that yourself. Clear the job when it has ended.";
            case Writer.Nobody() -> "The service ended before the job did. " + left;
        };
    }
}
