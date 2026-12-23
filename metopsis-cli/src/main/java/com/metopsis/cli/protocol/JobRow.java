package com.metopsis.cli.protocol;

import com.metopsis.cli.protocol.JobStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * One line in the list of jobs.
 *
 * @param number the number the service gave the job
 * @param name the name of its input, without the folder; for several, of the first one and how many more
 * @param length how long the result will be; empty if unknown
 * @param time how much of it has been written; empty before the first progress
 * @param speed how fast it goes compared to playing; empty while unknown
 * @param finishedAt when it ended; for an interrupted job, when that was noticed
 * @param reason why it failed, in one line; empty unless it failed
 */
public record JobRow(
        long number,
        String name,
        JobStatus state,
        Optional<Duration> length,
        Optional<Duration> time,
        Optional<Double> speed,
        Optional<Long> sizeBytes,
        Optional<Instant> startedAt,
        Optional<Instant> finishedAt,
        Optional<String> reason) {

    private static final double PERCENT = 100;

    /** The part that is done, from 0 to 100; empty if the length is unknown. */
    public Optional<Double> percent() {
        double done = time.orElse(Duration.ZERO).toMillis();
        return length.map(Duration::toMillis)
                .filter(total -> total > 0)
                .map(total -> Math.clamp(PERCENT * done / total, 0, PERCENT));
    }

    /** The time until it is done at the present speed; empty if that can't be told. */
    public Optional<Duration> timeLeft() {
        if (length.isEmpty() || time.isEmpty() || speed.filter(value -> value > 0).isEmpty()) {
            return Optional.empty();
        }
        long millis = Math.max(0, length.get().minus(time.get()).toMillis());
        return Optional.of(Duration.ofMillis(Math.round(millis / speed.get())));
    }
}
