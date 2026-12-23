package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.Settings;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * What an old job did, to run it again.
 *
 * @param ending the ending of its file, such as {@code .mkv}; empty if it had none, or for a folder
 * @param output its file or folder; empty if a new one can't have a name like that
 */
record Before(Settings settings, Optional<String> ending, Optional<Path> output) {

    /** With this option, FFmpeg puts the date and the time into the name. Nobody can tell which files that replaces. */
    private static final String NAMES_FROM_TIME = "-strftime";

    /** Asks the disk, so only in the background. */
    static Before of(Settings settings, String output) {
        String name = Locations.nameOf(output);
        Optional<Path> usable = Optional.of(Path.of(output))
                .filter(path -> !hasNamesFromTime(settings))
                .filter(path -> path.getParent() != null && Files.isWritable(path.getParent()));
        return new Before(
                settings, settings instanceof Settings.Streaming ? Optional.empty() : Locations.endingOf(name), usable);
    }

    private static boolean hasNamesFromTime(Settings settings) {
        return settings instanceof Settings.Options options && options.arguments().contains(NAMES_FROM_TIME);
    }

    /** Whether this goal does the same, on the graphics card or not. */
    boolean isLike(Goal goal) {
        return goal.settings().equals(settings.on(EncodeOn.PROCESSOR))
                && (goal.makesFolder() || ending.map(goal.ending()::endsWith).orElse(true));
    }

    /** The input of the old job, whose new file gets the old folder and name if possible. */
    Picked named(Picked input) {
        return output.map(old -> {
            String name = old.getFileName().toString();
            return input.withOutput(old.getParent(), name.substring(0, name.length() - ending.orElse("").length()));
        }).orElse(input);
    }

    /** These inputs, with {@link #named} if they repeat an old job. */
    static List<Picked> named(List<Picked> inputs, Optional<Before> before) {
        return before.map(old -> inputs.stream().map(old::named).toList()).orElse(inputs);
    }
}
