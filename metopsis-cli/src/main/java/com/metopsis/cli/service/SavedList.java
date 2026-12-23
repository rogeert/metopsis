package com.metopsis.cli.service;

import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
import com.metopsis.core.FFmpegProcess;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The list of jobs as it is saved. These records are only for the file: they must never change, because later versions
 * have to read them. A new version gets records of its own and turns these into them. {@code JobListFileTest} keeps a
 * file of version 1.
 *
 * @param lastNumber the last number that a job got
 */
public record SavedList(long lastNumber, List<Job> jobs) {

    /** A list without jobs, whose first job gets the number 1. */
    static final SavedList EMPTY = new SavedList(0, List.of());

    /** Copies the list. */
    public SavedList {
        jobs = List.copyOf(jobs);
    }

    /**
     * One job.
     *
     * @param replaces whether it may replace the output that existed when it was added
     * @param inputFile the input with all links resolved; empty for an address
     * @param outputFile the output with all links resolved
     * @param before what was there under the name of the output when the job was added
     * @param status how far it was. A job that was running when its service ended stays {@code RUNNING} here, so that
     *     the next service knows that it was interrupted
     * @param writer who may be writing the output
     */
    public record Job(
            long number,
            String input,
            String output,
            boolean replaces,
            Making settings,
            Optional<Duration> length,
            Optional<String> inputFile,
            String outputFile,
            Optional<Mark> before,
            JobStatus status,
            Optional<Instant> startedAt,
            Optional<Instant> finishedAt,
            Optional<Duration> time,
            Optional<Long> sizeBytes,
            Optional<String> reason,
            List<String> errors,
            Writer writer) {}

    /** The size and time of a file or folder. */
    public record Mark(long sizeBytes, Instant changedAt) {}

    /** Who may be writing the output of a job. */
    public sealed interface Writer {

        /** Nobody: the job hasn't started, or its FFmpeg has ended. */
        record Nobody() implements Writer {}

        /** An FFmpeg, but it isn't known which process it is. */
        record Unknown() implements Writer {}

        /** The FFmpeg of the job, with its start, because IDs are used again. */
        record Process(long id, Instant startedAt) implements Writer {}

        static Writer of(Optional<FFmpegProcess> process) {
            return process.<Writer>map(known -> new Process(known.id(), known.startedAt())).orElseGet(Unknown::new);
        }
    }

    /** The settings of a job. */
    public sealed interface Making {

        /** See {@link Settings.Codecs}. */
        record Codecs(Picture picture, Quality quality, PictureSize size, Sound sound, EncodeOn encodeOn)
                implements Making {}

        /** See {@link Settings.Options}. */
        record Options(List<String> arguments) implements Making {}

        /** See {@link Settings.Streaming}. */
        record Streaming(EncodeOn encodeOn) implements Making {}

        static Making of(Settings settings) {
            return switch (settings) {
                case Settings.Codecs(var picture, var quality, var size, var sound, var encodeOn) ->
                        new Codecs(picture, quality, size, sound, encodeOn);
                case Settings.Options(var arguments) -> new Options(arguments);
                case Settings.Streaming(var encodeOn) -> new Streaming(encodeOn);
            };
        }

        /** @throws IllegalArgumentException if they can't be right */
        default Settings settings() {
            return switch (this) {
                case Codecs(var picture, var quality, var size, var sound, var encodeOn) ->
                        new Settings.Codecs(picture, quality, size, sound, encodeOn);
                case Options(var arguments) -> new Settings.Options(arguments);
                case Streaming(var encodeOn) -> new Settings.Streaming(encodeOn);
            };
        }
    }
}
