package com.metopsis.core;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Finds the outputs among raw arguments. FFmpeg has hundreds of options, and only itself knows which of them have a
 * value. So after an option that isn't known here, something that looks like a file is taken both ways: as its value and
 * as an output. What follows then belongs to the options before it, or not.
 */
final class RawOutputs {

    /** Common options without a value. What follows is an output. */
    private static final Set<String> SWITCHES = Set.of(
            "-an", "-vn", "-sn", "-dn", "-shortest", "-copyts", "-start_at_zero", "-bitexact", "-copy_unknown",
            "-ignore_unknown", "-autoscale", "-noautoscale", "-force_fps");

    /** Common options whose value can look like a file, but never is an output. */
    private static final Set<String> WITH_TEXT = Set.of(
            "-vf", "-af", "-filter", "-filter_complex", "-lavfi", "-metadata", "-attach");

    /** What follows in an option such as {@code -metadata:s:a:0} says for which stream it is. */
    private static final String STREAM_SEPARATOR = ":";

    /** Not every ending that starts with a digit, because {@code 1.5M} is a number. */
    private static final Pattern LIKE_A_FILE =
            Pattern.compile(".*\\.(?:[A-Za-z][A-Za-z0-9]*|3gp|3g2|264|265)", Pattern.DOTALL);

    private final Set<PossibleOutput> outputs = new LinkedHashSet<>();

    /** The options that can belong to the next output, one map for each way to read what was before. */
    private Set<Map<Flag, String>> readings = Set.of(Map.of());

    private RawOutputs() {}

    static List<PossibleOutput> in(List<String> arguments) {
        RawOutputs raw = new RawOutputs();
        raw.read(arguments);
        return List.copyOf(raw.outputs);
    }

    private void read(List<String> arguments) {
        // The option directly before this argument, if it can have a value.
        Optional<String> option = Optional.empty();
        for (int i = 0; i < arguments.size(); i++) {
            String argument = arguments.get(i);
            if (option.filter(Flag.INPUT.text()::equals).isPresent()) {
                readings = Set.of(Map.of());
            } else if (argument.startsWith(Arguments.OPTION_PREFIX)) {
                option = Optional.of(argument).filter(name -> !SWITCHES.contains(withoutStream(name)));
                continue;
            } else if (option.isEmpty() || i == arguments.size() - 1) {
                addOutput(argument, true);
                readings = Set.of(Map.of());
            } else {
                readValue(option.get(), argument);
            }
            option = Optional.empty();
        }
    }

    private void readValue(String option, String value) {
        Optional<Flag> flag = PossibleOutput.readFlag(option);
        if (flag.isPresent()) {
            Set<Map<Flag, String>> changed = new LinkedHashSet<>();
            readings.forEach(reading -> {
                Map<Flag, String> more = new HashMap<>(reading);
                more.put(flag.get(), value);
                changed.add(Map.copyOf(more));
            });
            readings = changed;
        } else if (!WITH_TEXT.contains(withoutStream(option)) && LIKE_A_FILE.matcher(value).matches()) {
            addOutput(value, false);
            readings = new LinkedHashSet<>(readings);
            readings.add(Map.of());
        }
    }

    private static String withoutStream(String option) {
        return option.split(STREAM_SEPARATOR, 2)[0];
    }

    private void addOutput(String target, boolean isSure) {
        readings.forEach(options -> outputs.add(new PossibleOutput(options, target, isSure)));
    }
}
