package com.metopsis.cli.command;

import com.metopsis.cli.menu.Texts;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.engine.JobState;
import java.time.ZoneId;
import java.util.Locale;

/** Words for jobs. Scripts may look for them. */
final class JobTexts {

    private JobTexts() {}

    static String state(JobState state) {
        return state == JobState.QUEUED ? "waiting" : state.name().toLowerCase(Locale.ROOT);
    }

    /** Such as {@code running since 14:52} or {@code failed at 14:52: The disk is full}. */
    static String describeState(JobRow job) {
        String text = state(job.state());
        if (job.finishedAt().isPresent()) {
            text += " at " + Texts.time(job.finishedAt().get(), ZoneId.systemDefault());
        } else if (job.startedAt().isPresent()) {
            text += " since " + Texts.time(job.startedAt().get(), ZoneId.systemDefault());
        }
        return text + job.reason().map(reason -> ": " + reason).orElse("");
    }

    static String percent(JobRow job) {
        return isMoving(job) ? job.percent().orElseThrow().intValue() + " %" : "-";
    }

    /** Whether it runs and its progress is known. */
    static boolean isMoving(JobRow job) {
        return !job.state().isFinished() && job.startedAt().isPresent() && job.percent().isPresent();
    }
}
