package com.metopsis.cli.command;

import com.metopsis.cli.menu.Texts;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.JobStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;

/** Words for jobs. Scripts may look for them. */
final class JobTexts {

    private JobTexts() {}

    static String state(JobStatus state) {
        return state.name().toLowerCase(Locale.ROOT);
    }

    /** Such as {@code running since 14:52} or {@code failed at 14:52: The disk is full}. */
    static String describeState(JobRow job) {
        String text = state(job.state());
        if (job.state() == JobStatus.INTERRUPTED) {
            return text + job.startedAt().map(start -> ", started " + at(start)).orElse("");
        }
        if (job.finishedAt().isPresent()) {
            text += " " + at(job.finishedAt().get());
        } else if (job.startedAt().isPresent()) {
            text += " since " + when(job.startedAt().get());
        }
        return text + job.reason().map(reason -> ": " + reason).orElse("");
    }

    /** Such as {@code at 14:52} or {@code yesterday at 14:52}. */
    private static String at(Instant instant) {
        return isToday(instant) ? "at " + when(instant) : when(instant);
    }

    /** Such as {@code 14:52} or {@code yesterday at 14:52}. */
    private static String when(Instant instant) {
        String time = Texts.time(instant, ZoneId.systemDefault());
        return isToday(instant) ? time : Texts.day(instant, ZonedDateTime.now()) + " at " + time;
    }

    private static boolean isToday(Instant instant) {
        return instant.atZone(ZoneId.systemDefault()).toLocalDate().equals(LocalDate.now());
    }

    static String percent(JobRow job) {
        return isMoving(job) ? job.percent().orElseThrow().intValue() + " %" : "-";
    }

    /** Whether it runs and its progress is known. */
    static boolean isMoving(JobRow job) {
        return !job.state().isFinished() && job.startedAt().isPresent() && job.percent().isPresent();
    }
}
