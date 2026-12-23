package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.Settings;
import java.util.Optional;

/**
 * What an old job did, to run it again.
 *
 * @param ending the ending of its file, such as {@code .mkv}; empty if it had none, or for a folder
 */
record Before(Settings settings, Optional<String> ending) {

    static Before of(Settings settings, String output) {
        return new Before(settings, Locations.endingOf(Locations.nameOf(output)));
    }

    /** Whether this goal does the same, on the graphics card or not. */
    boolean isLike(Goal goal) {
        return goal.settings().equals(settings.on(EncodeOn.PROCESSOR))
                && (goal.makesFolder() || ending.map(goal.ending()::endsWith).orElse(true));
    }
}
