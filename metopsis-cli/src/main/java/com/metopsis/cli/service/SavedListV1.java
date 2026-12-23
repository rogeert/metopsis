package com.metopsis.cli.service;

import com.metopsis.cli.protocol.JobStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The first version of {@link SavedList}, only to read it. Its jobs had one input and one output. Like all saved
 * records, it must never change.
 *
 * @param lastNumber the last number that a job got
 */
public record SavedListV1(long lastNumber, List<Job> jobs) {

    /** Copies the list. */
    public SavedListV1 {
        jobs = List.copyOf(jobs);
    }

    /** See {@link SavedList.Job}. */
    public record Job(
            long number,
            String input,
            String output,
            boolean replaces,
            SavedList.Making settings,
            Optional<Duration> length,
            Optional<String> inputFile,
            String outputFile,
            Optional<SavedList.Mark> before,
            JobStatus status,
            Optional<Instant> startedAt,
            Optional<Instant> finishedAt,
            Optional<Duration> time,
            Optional<Long> sizeBytes,
            Optional<String> reason,
            List<String> errors,
            SavedList.Writer writer) {

        private SavedList.Job toPresent() {
            return new SavedList.Job(
                    number, List.of(input), output, replaces, settings, length, inputFile.stream().toList(),
                    List.of(outputFile), before, status, startedAt, finishedAt, time, sizeBytes, reason,
                    errors, writer);
        }
    }

    /** The same list in the present version. */
    SavedList toPresent() {
        return new SavedList(lastNumber, jobs.stream().map(Job::toPresent).toList());
    }
}
