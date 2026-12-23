package com.metopsis.cli.service;

import com.metopsis.cli.protocol.IfTaken;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.NewJob;
import com.metopsis.cli.protocol.Writer;
import com.metopsis.core.FFmpegTask;
import com.metopsis.engine.Job;
import com.metopsis.engine.JobId;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** A job in the list of the service, from this run or an earlier one. Guarded by the lock of {@link ServiceJobs}. */
final class ListedJob {

    /** On Linux, Java works the start out from a clock in whole seconds, which can move by one. */
    private static final Duration START_TOLERANCE = Duration.ofSeconds(2);

    private final long number;
    private final NewJob wish;

    /** The identities are worked out once, because a disk that doesn't answer may not hold up others later. */
    private final Path output;
    private final Optional<FileIdentity> inputFile;
    private final FileIdentity outputFile;

    private final Optional<SavedList.Mark> before;

    /** What the job does, if that was worked out already. */
    private Optional<FFmpegTask> task = Optional.empty();

    /** Present from the start of the job until its end. */
    private Optional<Job> run = Optional.empty();

    /** How far it is, unless the engine knows that. */
    private Outcome outcome = Outcome.WAITING;

    private boolean isStopWanted;

    /** The FFmpeg of the job, until it has ended. */
    private Optional<SavedList.Process> writer = Optional.empty();

    /** Whether its FFmpeg may go on, but isn't known. */
    private boolean mayBeWritten;

    ListedJob(
            long number, NewJob wish, Path output, Optional<FileIdentity> inputFile, FileIdentity outputFile,
            Optional<SavedList.Mark> before) {
        this.number = number;
        this.wish = wish;
        this.output = output;
        this.inputFile = inputFile;
        this.outputFile = outputFile;
        this.before = before;
    }

    /**
     * A job from the file. One that was running is interrupted.
     *
     * @throws IllegalArgumentException if it can't be right
     */
    static ListedJob of(SavedList.Job saved) {
        ListedJob job = new ListedJob(
                saved.number(),
                new NewJob(
                        saved.input(), saved.output(), saved.replaces() ? IfTaken.REPLACE : IfTaken.REFUSE,
                        saved.settings().settings(), saved.length()),
                Path.of(saved.output()),
                saved.inputFile().map(Path::of).map(FileIdentity::new),
                new FileIdentity(Path.of(saved.outputFile())),
                saved.before());
        if (wasRunning(saved)) {
            job.outcome = Outcome.interrupted(saved.startedAt());
            job.mayBeWritten = saved.writer().isEmpty();
        } else {
            job.outcome = new Outcome(
                    saved.status(), saved.startedAt(), saved.finishedAt(), saved.time(), Optional.empty(),
                    saved.sizeBytes(), saved.reason(), saved.errors());
        }
        job.writer = saved.writer();
        job.forgetEndedWriter();
        return job;
    }

    static boolean wasRunning(SavedList.Job saved) {
        return !saved.status().isFinished() && saved.status() != JobStatus.WAITING;
    }

    SavedList.Job saved() {
        Outcome now = now();
        return new SavedList.Job(
                number, wish.input(), output.toString(), replaces(), SavedList.Making.of(wish.settings()),
                wish.length(), inputFile.map(file -> file.path().toString()), outputFile.path().toString(), before,
                now.status(), now.startedAt(), now.finishedAt(), now.time(), now.sizeBytes(), now.reason(),
                now.errors(), writer);
    }

    long number() {
        return number;
    }

    String name() {
        return Locations.nameOf(wish.input());
    }

    NewJob wish() {
        return wish;
    }

    Path output() {
        return output;
    }

    FileIdentity outputFile() {
        return outputFile;
    }

    Stream<FileIdentity> files() {
        return Stream.concat(Stream.of(outputFile), inputFile.stream());
    }

    Optional<SavedList.Mark> before() {
        return before;
    }

    /** Only what existed when the job was added, and only if the user wanted that. */
    boolean replaces() {
        return wish.ifTaken() == IfTaken.REPLACE && before.isPresent();
    }

    Optional<FFmpegTask> task() {
        return task;
    }

    void prepared(FFmpegTask made) {
        task = Optional.of(made);
    }

    Outcome now() {
        return run.map(job -> Outcome.of(job.snapshot(), isStopWanted)).orElse(outcome);
    }

    JobStatus status() {
        return now().status();
    }

    boolean isUnfinished() {
        return !status().isFinished();
    }

    boolean isWaiting() {
        return status() == JobStatus.WAITING;
    }

    boolean isIn(JobId id) {
        return run.filter(job -> job.id().equals(id)).isPresent();
    }

    void become(Outcome next) {
        outcome = next;
    }

    void runsAs(Job job) {
        run = Optional.of(job);
        writer = job.process().map(SavedList.Process::of);
    }

    /** Keeps how the job ended, and lets go of the engine. */
    void settle() {
        outcome = now();
        run = Optional.empty();
        writer = Optional.empty();
        task = Optional.empty();
    }

    /** Stops it, or takes it off if it hasn't started. */
    void stop() {
        isStopWanted = true;
        if (run.isPresent()) {
            run.get().stop();
        } else if (outcome.status() == JobStatus.WAITING) {
            outcome = Outcome.cancelled();
        }
    }

    /** Whether an FFmpeg that outlived its service still writes the output. Only looks. */
    boolean isWrittenByOther() {
        if (run.isPresent()) {
            return false;
        }
        forgetEndedWriter();
        return writer.isPresent();
    }

    /** For good, because its ID can be used again. */
    private void forgetEndedWriter() {
        writer = writer.filter(ListedJob::isAlive);
    }

    private static boolean isAlive(SavedList.Process process) {
        return ProcessHandle.of(process.id())
                .filter(ProcessHandle::isAlive)
                .flatMap(found -> found.info().startInstant())
                .filter(start -> isClose(start, process.startedAt()))
                .isPresent();
    }

    private static boolean isClose(Instant one, Instant other) {
        return Duration.between(one, other).abs().compareTo(START_TOLERANCE) <= 0;
    }

    Writer writer() {
        if (isWrittenByOther()) {
            return new Writer.Process(writer.orElseThrow().id());
        }
        return mayBeWritten ? new Writer.Unknown() : new Writer.Nobody();
    }

    JobRow row() {
        Outcome now = now();
        return new JobRow(
                number, name(), now.status(), wish.length().filter(Duration::isPositive), now.time(), now.speed(),
                now.sizeBytes(), now.startedAt(), now.finishedAt(), now.reason());
    }

    List<String> errors() {
        return now().errors();
    }
}
