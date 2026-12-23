package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.IfTaken;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.NewJob;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.core.FFmpegFailedException;
import com.metopsis.core.FFmpegTask;
import com.metopsis.core.MediaInfo;
import com.metopsis.core.Progress;
import com.metopsis.core.VideoCodec;
import com.metopsis.core.VideoEncoder;
import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobSnapshot;
import com.metopsis.engine.JobState;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The jobs of the service, with what the engine doesn't know about them: number, input, output, settings and length.
 *
 * <p>Whoever wants to keep the list over a restart only has to change this class.
 */
final class ServiceJobs {

    private static final Logger LOG = LoggerFactory.getLogger(ServiceJobs.class);

    private final JobEngine engine;
    private final InputProbe inputs;
    private final GraphicsCard card;
    private final Map<Long, Entry> entries = new LinkedHashMap<>();
    private long lastNumber;
    private boolean closing;

    /** Finds the encoder of the graphics card, or fails. */
    interface GraphicsCard {

        VideoEncoder encoderFor(VideoCodec codec) throws InterruptedException;
    }

    ServiceJobs(JobEngine engine, InputProbe inputs, GraphicsCard card) {
        this.engine = engine;
        this.inputs = inputs;
        this.card = card;
        engine.addListener(this::logEnd);
    }

    /** Without names and messages, because they can contain passwords. */
    private void logEnd(JobSnapshot job) {
        if (job.state().isFinished()) {
            LOG.info("Job {} ended: {}.", numberOf(job.id()), job.state());
        }
    }

    private synchronized long numberOf(JobId id) {
        return entries.entrySet().stream()
                .filter(entry -> entry.getValue().job().id().equals(id))
                .mapToLong(Map.Entry::getKey)
                .findFirst()
                .orElse(0);
    }

    /**
     * A job with what it uses. The identities are worked out once, because a disk that doesn't answer may not hold up
     * others later.
     *
     * @param inputFile empty for an address
     */
    private record Entry(
            NewJob wish, Path output, Optional<FileIdentity> inputFile, FileIdentity outputFile, Job job) {

        JobState state() {
            return job.snapshot().state();
        }

        boolean isUnfinished() {
            return !state().isFinished();
        }

        Stream<FileIdentity> files() {
            return Stream.concat(Stream.of(outputFile), inputFile.stream());
        }
    }

    Answer.Added add(NewJob wish) throws RefusedException, InterruptedException {
        // Everything that asks the disk comes before the lock: a network folder can take half a minute.
        Path wanted = fullPath(wish.output());
        if (wanted.getParent() == null || !Files.isDirectory(wanted.getParent())) {
            throw new RefusedException(Refusal.NO_FOLDER, String.valueOf(wanted.getParent()));
        }
        Optional<FileIdentity> input = identityOf(wish.input());
        boolean mayNumber = wish.ifTaken() == IfTaken.NUMBER;
        if (!mayNumber) {
            checkOutput(wish, wanted, input);
        }
        TaskMaker maker = makerFor(wish);
        while (true) {
            Path output = mayNumber ? firstFree(wanted, input) : wanted;
            FileIdentity outputFile = FileIdentity.of(output);
            FFmpegTask task = taskFor(maker, output);
            Optional<Answer.Added> added = addIfStillFree(wish, task, output, input, outputFile);
            if (added.isPresent()) {
                return added.get();
            }
            if (!mayNumber) {
                throw new RefusedException(Refusal.OUTPUT_IN_USE, wanted.toString());
            }
            // Another client took this name meanwhile.
        }
    }

    /** Empty if a job uses the output by now. */
    private synchronized Optional<Answer.Added> addIfStillFree(
            NewJob wish, FFmpegTask task, Path output, Optional<FileIdentity> input, FileIdentity outputFile)
            throws RefusedException {
        if (closing) {
            throw new RefusedException(Refusal.STOPPING, "");
        }
        if (input.isPresent()
                && unfinished().stream().map(Entry::outputFile).anyMatch(input.get()::overlaps)) {
            throw new RefusedException(Refusal.INPUT_UNFINISHED, wish.input());
        }
        Set<FileIdentity> inUse = filesInUse();
        if (inUse.stream().anyMatch(outputFile::contains)) {
            return Optional.empty();
        }
        // Another name wouldn't help.
        if (inUse.stream().anyMatch(used -> used.contains(outputFile))) {
            throw new RefusedException(Refusal.OUTPUT_IN_USE, output.toString());
        }
        Job job = engine.submit(Locations.nameOf(wish.input()), task);
        lastNumber++;
        entries.put(lastNumber, new Entry(wish, output, input, outputFile, job));
        JobState state = job.snapshot().state();
        LOG.info("Job {} was added.", lastNumber);
        return Optional.of(new Answer.Added(lastNumber, output.toString(), state));
    }

    /** The name the output would get if the job was added now. */
    Answer.Name freeName(String input, String output) throws RefusedException {
        return new Answer.Name(firstFree(fullPath(output), identityOf(input)).toString());
    }

    /** Checks a name that the user chose. */
    private void checkOutput(NewJob wish, Path output, Optional<FileIdentity> input) throws RefusedException {
        boolean replaces = wish.ifTaken() == IfTaken.REPLACE && exists(output);
        if (input.filter(FileIdentity.of(output)::equals).isPresent()
                || replaces && input.isPresent() && SameFiles.isAnyOf(input.stream().toList(), output)) {
            throw new RefusedException(Refusal.OUTPUT_IS_INPUT, output.toString());
        }
        if (input.filter(FileIdentity.of(output)::overlaps).isPresent()) {
            throw new RefusedException(Refusal.INPUT_INSIDE_OUTPUT, output.toString());
        }
        Set<FileIdentity> inUse = filesInUse();
        if (inUse.stream().anyMatch(FileIdentity.of(output)::overlaps)
                || replaces && SameFiles.isAnyOf(inUse, output)) {
            throw new RefusedException(Refusal.OUTPUT_IN_USE, output.toString());
        }
        if (wish.ifTaken() == IfTaken.REFUSE && exists(output)) {
            throw new RefusedException(Refusal.OUTPUT_EXISTS, output.toString());
        }
        if (replaces && wish.settings() instanceof Settings.Streaming && !Files.isDirectory(output)) {
            throw new RefusedException(Refusal.NOT_A_FOLDER, output.toString());
        }
    }

    /** Empty for an address. */
    private static Optional<FileIdentity> identityOf(String input) throws RefusedException {
        if (!Locations.isAddress(input)) {
            return Optional.of(FileIdentity.of(fullPath(input)));
        }
        if (!Locations.isNetworkAddress(input)) {
            throw new RefusedException(Refusal.UNKNOWN_ADDRESS, input);
        }
        return Optional.empty();
    }

    /** Makes the task once the name of the output is known. */
    private interface TaskMaker {

        FFmpegTask make(Path output);
    }

    private TaskMaker makerFor(NewJob wish) throws RefusedException, InterruptedException {
        String input = wish.input();
        boolean replace = wish.ifTaken() == IfTaken.REPLACE;
        return switch (wish.settings()) {
            case Settings.Codecs codecs -> {
                Optional<VideoEncoder> encoder = codecs.encodeOn() == EncodeOn.GRAPHICS_CARD
                        ? encoderOnCard(JobCommand.codecOf(codecs.picture())) : Optional.empty();
                yield output -> JobCommand.of(input, output, codecs, encoder, replace);
            }
            case Settings.Options options -> output -> JobCommand.of(input, output, options, replace);
            case Settings.Streaming(EncodeOn encodeOn) -> {
                MediaInfo media = inputs.read(input);
                Optional<VideoEncoder> encoder = encodeOn == EncodeOn.GRAPHICS_CARD
                        ? encoderOnCard(VideoCodec.H264) : Optional.empty();
                yield output -> JobCommand.streaming(input, media, output, encoder, replace);
            }
        };
    }

    /** Never empty. */
    private Optional<VideoEncoder> encoderOnCard(VideoCodec codec) throws RefusedException, InterruptedException {
        try {
            return Optional.of(card.encoderFor(codec));
        } catch (FFmpegFailedException e) {
            // Not the message, whose advice is for programs that use the library.
            LOG.info("The graphics card can't encode {}: {}", codec, String.join("; ", e.errors()));
            // The first error is the cause, and the others follow from it.
            throw new RefusedException(refusalFor(e.errors()), e.errors().stream().findFirst().orElse(""));
        }
    }

    private static Refusal refusalFor(List<String> errors) {
        if (FailureReason.CARD_BUSY.isIn(errors)) {
            return Refusal.GRAPHICS_CARD_BUSY;
        }
        return FailureReason.NO_ENCODER.isIn(errors) ? Refusal.NO_CARD_IN_FFMPEG : Refusal.NO_GRAPHICS_CARD;
    }

    private static FFmpegTask taskFor(TaskMaker maker, Path output) throws RefusedException {
        try {
            return maker.make(output);
        } catch (IllegalArgumentException e) {
            throw new RefusedException(Refusal.INVALID, e.getMessage());
        }
    }

    private Path firstFree(Path wanted, Optional<FileIdentity> input) {
        Set<FileIdentity> taken = new HashSet<>(filesInUse());
        input.ifPresent(taken::add);
        return NumberedNames.firstFree(
                wanted, path -> exists(path) || taken.stream().anyMatch(FileIdentity.of(path)::contains));
    }

    /** All that unfinished jobs read or write. */
    private synchronized Set<FileIdentity> filesInUse() {
        return unfinished().stream()
                .flatMap(Entry::files)
                .collect(Collectors.toSet());
    }

    /** A link that leads nowhere counts too. */
    private static boolean exists(Path file) {
        return Files.exists(file, LinkOption.NOFOLLOW_LINKS);
    }

    private static Path fullPath(String text) throws RefusedException {
        try {
            Path path = Path.of(text);
            if (path.isAbsolute() && path.getFileName() != null) {
                return path.normalize();
            }
            throw new RefusedException(Refusal.INVALID, text);
        } catch (InvalidPathException e) {
            throw new RefusedException(Refusal.INVALID, text);
        }
    }

    synchronized Answer.JobList list(String run) {
        dropForgotten();
        return new Answer.JobList(
                run,
                entries.entrySet().stream().map(entry -> row(entry.getKey(), entry.getValue())).toList(),
                unfinished().stream()
                        .filter(entry -> entry.state() != JobState.QUEUED)
                        .map(entry -> entry.output().toString())
                        .toList());
    }

    synchronized Answer.JobDetails details(long number) throws RefusedException {
        Entry entry = find(number);
        JobSnapshot snapshot = entry.job().snapshot();
        NewJob wish = entry.wish();
        return new Answer.JobDetails(
                row(number, entry), wish.input(), entry.output().toString(), wish.settings(), snapshot.errors());
    }

    synchronized Answer.JobsStopping stop(long number) throws RefusedException {
        return stop(List.of(find(number)));
    }

    synchronized Answer.JobsStopping stopAll() {
        return stop(unfinished());
    }

    /** Waiting jobs go first, so that none of them starts in place of one that is stopped. */
    private static Answer.JobsStopping stop(List<Entry> chosen) {
        List<Entry> open = chosen.stream().filter(Entry::isUnfinished).toList();
        List<Entry> waiting = open.stream().filter(entry -> entry.state() == JobState.QUEUED).toList();
        waiting.forEach(entry -> entry.job().stop());
        open.stream().filter(entry -> !waiting.contains(entry)).forEach(entry -> entry.job().stop());
        int cancelled = Math.toIntExact(
                waiting.stream().filter(entry -> entry.state() == JobState.CANCELLED).count());
        return new Answer.JobsStopping(open.size() - cancelled, cancelled);
    }

    /**
     * Takes no more jobs from now on. The engine must be closed next.
     *
     * @return how many jobs haven't finished
     * @throws RefusedException if there are such jobs and they may not be stopped; then nothing changes
     */
    synchronized int beginClosing(boolean stopJobs) throws RefusedException {
        int open = unfinished().size();
        if (open > 0 && !stopJobs) {
            throw new RefusedException(Refusal.JOBS_UNFINISHED, String.valueOf(open));
        }
        closing = true;
        return open;
    }

    synchronized Answer.ServiceState state(int maxRunning, String ffmpegVersion) {
        dropForgotten();
        List<JobState> states = entries.values().stream().map(Entry::state).toList();
        int finished = Math.toIntExact(states.stream().filter(JobState::isFinished).count());
        int waiting = Math.toIntExact(states.stream().filter(state -> state == JobState.QUEUED).count());
        return new Answer.ServiceState(
                closing, states.size() - finished - waiting, waiting, finished, maxRunning, ffmpegVersion);
    }

    private synchronized List<Entry> unfinished() {
        return entries.values().stream().filter(Entry::isUnfinished).toList();
    }

    private Entry find(long number) throws RefusedException {
        dropForgotten();
        Entry entry = entries.get(number);
        if (entry == null) {
            throw new RefusedException(Refusal.UNKNOWN_JOB, String.valueOf(number));
        }
        return entry;
    }

    /** The engine keeps only so many finished jobs. */
    private void dropForgotten() {
        entries.values().removeIf(entry -> engine.find(entry.job().id()).isEmpty());
    }

    private static JobRow row(long number, Entry entry) {
        JobSnapshot job = entry.job().snapshot();
        Optional<Progress> progress = job.progress();
        return new JobRow(
                number,
                job.name(),
                job.state(),
                entry.wish().length().filter(Duration::isPositive),
                progress.map(Progress::time),
                progress.map(Progress::speed).filter(OptionalDouble::isPresent).map(OptionalDouble::getAsDouble),
                progress.map(Progress::sizeBytes).filter(OptionalLong::isPresent).map(OptionalLong::getAsLong),
                job.startedAt(),
                job.finishedAt(),
                job.failure().map(failure -> FailureReason.of(job)));
    }
}
