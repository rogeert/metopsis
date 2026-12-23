package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.Settings;
import java.util.Optional;

/**
 * What an old job did, to run it again.
 *
 * @param ending the ending of its file, such as {@code .mkv}; empty if it had none
 */
record Before(Settings settings, Optional<String> ending) {

    static Before of(Settings settings, String output) {
        return new Before(settings, NameScreen.endingOf(Locations.nameOf(output)));
    }

    /** Whether this goal does the same. */
    boolean isLike(Goal goal) {
        return goal.settings().equals(settings) && ending.map(goal.ending()::endsWith).orElse(true);
    }
}
