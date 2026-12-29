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
import com.metopsis.engine.JobState;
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
    private final List<Path> outputs;
    private final List<FileIdentity> inputFiles;
    private final List<FileIdentity> outputFiles;

    private final Optional<SavedList.Mark> before;

    /** What the job does, if that was worked out already. */
    private Optional<FFmpegTask> task = Optional.empty();

    /** Present from the start of the job until its end. */
    private Optional<Job> run = Optional.empty();

    /** How far it is, unless the engine knows that. */
    private Outcome outcome = Outcome.WAITING;

    private boolean isStopWanted;

    private SavedList.Writer writer = new SavedList.Writer.Nobody();

    /** Whether it was interrupted by the end of an earlier service. That was reported when this one started. */
    private boolean wasInterruptedBefore;

    /** @throws IllegalArgumentException if such settings can't have this output */
    ListedJob(
            long number, NewJob wish, Path output, List<FileIdentity> inputFiles, List<FileIdentity> outputFiles,
            Optional<SavedList.Mark> before) {
        this.number = number;
        this.wish = wish;
        this.output = output;
        this.outputs = RecipeCommands.filesOf(wish.settings(), output);
        this.inputFiles = List.copyOf(inputFiles);
        this.outputFiles = List.copyOf(outputFiles);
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
                        saved.inputs(), saved.output(), saved.replaces() ? IfTaken.REPLACE : IfTaken.REFUSE,
                        saved.settings().settings(), saved.length()),
                Path.of(saved.output()),
                identities(saved.inputFiles()),
                identities(saved.outputFiles()),
                saved.before());
        if (wasRunning(saved)) {
            job.outcome = Outcome.interrupted(saved.startedAt());
        } else {
            job.outcome = new Outcome(
                    saved.status(), saved.startedAt(), saved.finishedAt(), saved.time(), Optional.empty(),
                    saved.sizeBytes(), saved.reason(), saved.errors());
        }
        job.wasInterruptedBefore = job.outcome.status() == JobStatus.INTERRUPTED;
        job.writer = saved.writer();
        return job;
    }

    private static List<FileIdentity> identities(List<String> files) {
        return files.stream().map(Path::of).map(FileIdentity::new).toList();
    }

    private static List<String> paths(List<FileIdentity> files) {
        return files.stream().map(file -> file.path().toString()).toList();
    }

    static boolean wasRunning(SavedList.Job saved) {
        return !saved.status().isFinished() && saved.status() != JobStatus.WAITING;
    }

    SavedList.Job saved() {
        Outcome now = now();
        boolean isNews = now.status() == JobStatus.INTERRUPTED && !wasInterruptedBefore;
        return new SavedList.Job(
                number, wish.inputs(), output.toString(), replaces(), SavedList.Making.of(wish.settings()),
                wish.length(), paths(inputFiles), paths(outputFiles), before,
                isNews ? JobStatus.RUNNING : now.status(), now.startedAt(), now.finishedAt(), now.time(),
                now.sizeBytes(), now.reason(), now.errors(), writer);
    }

    long number() {
        return number;
    }

    /** Never blank, unlike the name of a file or an address can be. */
    String name() {
        String first = Locations.nameOf(wish.inputs().getFirst());
        return Locations.firstAndMore(first.isBlank() ? "Job " + number : first, wish.inputs().size());
    }

    NewJob wish() {
        return wish;
    }

    Path output() {
        return output;
    }

    /** The files or the folder it makes. */
    List<Path> outputs() {
        return outputs;
    }

    List<FileIdentity> outputFiles() {
        return outputFiles;
    }

    Stream<FileIdentity> files() {
        return Stream.concat(outputFiles.stream(), inputFiles.stream());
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

    /** While the engine starts FFmpeg, its job is still queued. For the list, it was started already. */
    Outcome now() {
        return run.map(Job::snapshot)
                .filter(job -> job.state() != JobState.QUEUED)
                .map(job -> Outcome.of(job, isStopWanted))
                .orElse(outcome);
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

    /** From now on, there may be an FFmpeg. */
    void starts() {
        outcome = Outcome.started();
        writer = new SavedList.Writer.Unknown();
    }

    void runsAs(Job job) {
        run = Optional.of(job);
    }

    /** To be called once FFmpeg runs, so that the next service can recognise it. */
    void noteProcess() {
        run.ifPresent(job -> writer = SavedList.Writer.of(job.process()));
    }

    /** It wasn't started after all. */
    void waitsAgain() {
        outcome = Outcome.WAITING;
        writer = new SavedList.Writer.Nobody();
    }

    /** It couldn't be started. */
    void fails(String reason) {
        outcome = Outcome.failed(reason);
        writer = new SavedList.Writer.Nobody();
        task = Optional.empty();
    }

    /** Keeps how the job ended, and lets go of the engine. Does nothing for a job of an earlier service. */
    void settle() {
        if (run.isEmpty()) {
            return;
        }
        outcome = now();
        run = Optional.empty();
        writer = new SavedList.Writer.Nobody();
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

    /** Whether an FFmpeg that outlived its service still writes the output. */
    boolean isWrittenByOther() {
        return writer() instanceof Writer.Process;
    }

    /** The same, or that isn't known. */
    boolean mayBeWrittenByOther() {
        return !(writer() instanceof Writer.Nobody);
    }

    /** Who writes the output although the job doesn't run. Only looks. */
    Writer writer() {
        if (run.isPresent()) {
            return new Writer.Nobody();
        }
        Writer now = switch (writer) {
            case SavedList.Writer.Nobody() -> new Writer.Nobody();
            case SavedList.Writer.Unknown() -> new Writer.Unknown();
            case SavedList.Writer.Process(long id, Instant startedAt) -> lookFor(id, startedAt);
        };
        if (now instanceof Writer.Nobody) {
            // For good, because its ID can be used again.
            writer = new SavedList.Writer.Nobody();
        }
        return now;
    }

    private static Writer lookFor(long id, Instant startedAt) {
        Optional<ProcessHandle> found = ProcessHandle.of(id).filter(ProcessHandle::isAlive);
        if (found.isEmpty()) {
            return new Writer.Nobody();
        }
        Optional<Instant> start = found.get().info().startInstant();
        if (start.isEmpty()) {
            return new Writer.Unknown();
        }
        return isClose(start.get(), startedAt) ? new Writer.Process(id) : new Writer.Nobody();
    }

    private static boolean isClose(Instant one, Instant other) {
        return Duration.between(one, other).abs().compareTo(START_TOLERANCE) <= 0;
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
