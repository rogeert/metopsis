package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.IfTaken;
import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.NewJob;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.core.FFmpegCommand;
import com.metopsis.core.FFmpegFailedException;
import com.metopsis.core.FFmpegTask;
import com.metopsis.core.MediaInfo;
import com.metopsis.core.VideoCodec;
import com.metopsis.core.VideoEncoder;
import com.metopsis.core.VideoStream;
import com.metopsis.engine.EngineSettings;
import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobSnapshot;
import com.metopsis.engine.JobState;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The jobs of the service, with what the engine doesn't know about them: number, inputs, output, settings and length.
 *
 * <p>The list is saved whenever it changes, so that it survives the end of the service. That is why the queue is here
 * and not in the engine: the file must say that a job was started before FFmpeg is. Otherwise a crash in between could
 * make the next service start it once more. What can't be saved isn't started.
 */
final class ServiceJobs {

    private static final Logger LOG = LoggerFactory.getLogger(ServiceJobs.class);

    /** How long to wait after a failed attempt to save the list. */
    private static final Duration SAVE_AGAIN = Duration.ofSeconds(10);

    /** The service doesn't put off its end for ever. */
    private static final int LAST_ATTEMPTS = 5;
    private static final Duration LAST_PAUSE = Duration.ofSeconds(1);

    private static final String STARTER = "starter";

    private final JobEngine engine;
    private final EngineSettings settings;
    private final InputProbe inputs;
    private final GraphicsCard card;
    private final JobListFile file;
    private final Thread starter = Thread.ofPlatform().name(STARTER).daemon().unstarted(this::startWaiting);

    // Guarded by this.
    private final Map<Long, ListedJob> jobs = new LinkedHashMap<>();
    private long lastNumber;
    private boolean closing;
    private boolean isSaved = true;
    private Optional<Path> damagedList = Optional.empty();
    private int interrupted;

    /** The job that is about to start. Its turn is taken. */
    private Optional<ListedJob> preparing = Optional.empty();

    /** Finds the encoder of the graphics card, or fails. */
    interface GraphicsCard {

        VideoEncoder encoderFor(VideoCodec codec) throws InterruptedException;
    }

    ServiceJobs(JobEngine engine, EngineSettings settings, InputProbe inputs, GraphicsCard card, JobListFile file) {
        this.engine = engine;
        this.settings = settings;
        this.inputs = inputs;
        this.card = card;
        this.file = file;
    }

    /**
     * Loads the list. Must be the first call. Jobs that wait start after {@link #begin()}.
     *
     * @throws IOException if the list can't be read, or not on this system
     */
    synchronized void load() throws IOException, JobListFile.NewerVersionException {
        JobListFile.Loaded loaded = file.load();
        damagedList = loaded.damagedCopy();
        lastNumber = loaded.list().lastNumber();
        interrupted = Math.toIntExact(loaded.list().jobs().stream().filter(ListedJob::wasRunning).count());
        try {
            loaded.list().jobs().forEach(saved -> jobs.put(saved.number(), ListedJob.of(saved)));
        } catch (InvalidPathException e) {
            // For example, a name with letters that the character set of this session doesn't have.
            throw new IOException("The list has a path that this system can't use now.", e);
        }
        engine.addListener(this::onChange);
    }

    /** Starts the jobs that wait, now and later. */
    synchronized void begin() {
        save();
        starter.start();
    }

    /** Lets no more jobs start, for the end of the program. */
    synchronized void startNoMore() {
        closing = true;
        notifyAll();
    }

    /** Ends what {@link #begin()} began. Must be called before the engine is closed. */
    void end() throws InterruptedException {
        startNoMore();
        starter.interrupt();
        starter.join();
    }

    /** Saves how the last jobs ended. The engine doesn't wait for ever until its listeners know that. */
    synchronized void saveLast() throws InterruptedException {
        jobs.values().forEach(ServiceJobs::settleIfFinished);
        for (int attempt = 1; !save() && attempt < LAST_ATTEMPTS; attempt++) {
            wait(LAST_PAUSE.toMillis());
        }
        if (!isSaved) {
            LOG.error("The list of jobs couldn't be saved at the end. Jobs that were taken off may come back.");
        }
    }

    private static void settleIfFinished(ListedJob job) {
        if (job.status().isFinished()) {
            job.settle();
        }
    }

    private synchronized void onChange(JobSnapshot change) {
        jobs.values().stream().filter(job -> job.isIn(change.id())).findFirst().ifPresent(job -> {
            if (change.state() == JobState.RUNNING) {
                job.noteProcess();
                save();
            }
            if (!change.state().isFinished()) {
                return;
            }
            job.settle();
            // Without names and messages, because they can contain passwords.
            LOG.info("Job {} ended: {}.", job.number(), job.status());
            dropOldest();
            save();
            notifyAll();
        });
    }

    /** Keeps only so many finished jobs. Those that ended first go first. */
    private void dropOldest() {
        List<ListedJob> finished = jobs.values().stream()
                .filter(job -> !job.isUnfinished() && !job.mayBeWrittenByOther())
                .sorted(Comparator.comparing(job -> job.now().finishedAt().orElse(Instant.MIN)))
                .toList();
        finished.stream()
                .limit(Math.max(0, finished.size() - settings.keptFinished()))
                .forEach(job -> jobs.remove(job.number()));
    }

    /** Returns whether it worked. If not, no job starts until it does. */
    private boolean save() {
        try {
            file.save(new SavedList(lastNumber, jobs.values().stream().map(ListedJob::saved).toList()));
            if (!isSaved) {
                LOG.info("The list of jobs can be saved again.");
            }
            isSaved = true;
            notifyAll();
        } catch (IOException e) {
            if (isSaved) {
                LOG.warn("The list of jobs can't be saved. No job starts until it can.", e);
            }
            isSaved = false;
            // The starter tries again after a while.
            notifyAll();
        }
        return isSaved;
    }

    // The queue.

    private void startWaiting() {
        try {
            while (true) {
                Optional<ListedJob> next = awaitTurn();
                if (next.isEmpty()) {
                    return;
                }
                prepareAndStart(next.get());
            }
        } catch (InterruptedException e) {
            // The service ends.
        }
    }

    /** Waits until a job may start. Empty if none may any more. */
    private synchronized Optional<ListedJob> awaitTurn() throws InterruptedException {
        while (!closing) {
            if (isSaved) {
                preparing = hasFreeTurn() ? firstWaiting() : Optional.empty();
                if (preparing.isPresent()) {
                    return preparing;
                }
                wait();
            } else {
                wait(SAVE_AGAIN.toMillis());
                if (!isSaved) {
                    save();
                }
            }
        }
        return Optional.empty();
    }

    private boolean hasFreeTurn() {
        long started = jobs.values().stream().filter(job -> job.isUnfinished() && !job.isWaiting()).count();
        return preparing.isEmpty() && started < settings.maxRunning();
    }

    private Optional<ListedJob> firstWaiting() {
        return jobs.values().stream().filter(ListedJob::isWaiting).findFirst();
    }

    /** The slow part comes first and without the lock: it asks the disk, and perhaps FFmpeg. */
    private void prepareAndStart(ListedJob job) throws InterruptedException {
        try {
            // A film can have changed while the recipe for it was waiting.
            FFmpegTask task = job.task().isPresent() && !job.wish().settings().isRecipe()
                    ? job.task().get() : taskFor(makerFor(job.wish()), job.output(), job.replaces());
            // Last, because asking the graphics card can take a while.
            List<Path> existing = existingFor(job.wish().inputs(), job.wish().settings(), job.output());
            if (!FileMark.of(existing).equals(job.before())) {
                fail(job, FailureReason.CHANGED_MEANWHILE);
                return;
            }
            synchronized (this) {
                job.prepared(task);
                // It can have been taken off meanwhile.
                if (!closing && job.isWaiting()) {
                    start(job);
                }
            }
        } catch (RefusedException e) {
            fail(job, FailureReason.of(e.answer()));
        } catch (IOException | RuntimeException e) {
            LOG.error("Job {} can't be started.", job.number(), e);
            fail(job, FailureReason.NOT_BY_FFMPEG);
        } finally {
            synchronized (this) {
                preparing = Optional.empty();
            }
        }
    }

    private synchronized void fail(ListedJob job, String reason) {
        if (job.isWaiting()) {
            job.fails(reason);
            LOG.info("Job {} couldn't be started.", job.number());
            dropOldest();
            save();
        }
    }

    /** Saves that the job was started, and only then starts it. If that can't be saved, the job goes on waiting. */
    private void start(ListedJob job) {
        job.starts();
        if (!save()) {
            job.waitsAgain();
            return;
        }
        try {
            job.runsAs(engine.submit(job.name(), job.task().orElseThrow()));
        } catch (IllegalStateException e) {
            // The program is ending.
            closing = true;
            job.waitsAgain();
        } catch (RuntimeException e) {
            // Otherwise it would take a turn for ever, and couldn't be stopped.
            LOG.error("Job {} can't be started.", job.number(), e);
            job.fails(FailureReason.NOT_BY_FFMPEG);
        }
        save();
    }

    Answer.Added add(NewJob wish) throws RefusedException, InterruptedException {
        // Everything that asks the disk comes before the lock: a network folder can take half a minute.
        Path wanted = fullPath(wish.output());
        if (wanted.getParent() == null || !Files.isDirectory(wanted.getParent())) {
            throw new RefusedException(Refusal.NO_FOLDER, String.valueOf(wanted.getParent()));
        }
        Map<String, FileIdentity> inputs = identitiesOf(wish.inputs());
        requireSaving();
        boolean mayNumber = wish.ifTaken() == IfTaken.NUMBER;
        if (!mayNumber) {
            checkOutput(wish, wanted, inputs.values());
        }
        // Before reading them, because an unfinished file can't be read.
        requireFinished(inputs);
        TaskMaker maker = makerFor(wish);
        while (true) {
            Path output = mayNumber ? firstFree(wish.inputs(), wish.settings(), wanted, inputs.values()) : wanted;
            Optional<SavedList.Mark> before = markOf(wish, output);
            boolean replaces = wish.ifTaken() == IfTaken.REPLACE && before.isPresent();
            FFmpegTask task = taskFor(maker, output, replaces);
            List<FileIdentity> outputs = filesOf(wish.settings(), output).stream().map(FileIdentity::of).toList();
            Optional<Answer.Added> added = addIfStillFree(wish, task, output, inputs, outputs, before);
            if (added.isPresent()) {
                return added.get();
            }
            if (!mayNumber) {
                throw new RefusedException(Refusal.OUTPUT_IN_USE, wanted.toString());
            }
            // Another client took this name meanwhile.
        }
    }

    /** Refuses a file that a job is still writing. */
    void requireFinished(String input) throws RefusedException {
        requireFinished(identitiesOf(List.of(input)));
    }

    /** No job may still be writing an input. */
    private synchronized void requireFinished(Map<String, FileIdentity> inputs) throws RefusedException {
        List<FileIdentity> written = inUse().stream().flatMap(job -> job.outputFiles().stream()).toList();
        for (Map.Entry<String, FileIdentity> input : inputs.entrySet()) {
            if (written.stream().anyMatch(input.getValue()::overlaps)) {
                throw new RefusedException(Refusal.INPUT_UNFINISHED, input.getKey());
            }
        }
    }

    private synchronized void requireSaving() throws RefusedException {
        if (!isSaved && !save()) {
            throw new RefusedException(Refusal.LIST_NOT_SAVED, "");
        }
    }

    private static Optional<SavedList.Mark> markOf(NewJob wish, Path output) throws RefusedException {
        try {
            return FileMark.of(existingFor(wish.inputs(), wish.settings(), output));
        } catch (IOException e) {
            throw new RefusedException(Refusal.INVALID, output.toString());
        }
    }

    /** Empty if a job uses the output by now. */
    private synchronized Optional<Answer.Added> addIfStillFree(
            NewJob wish, FFmpegTask task, Path output, Map<String, FileIdentity> inputs, List<FileIdentity> outputs,
            Optional<SavedList.Mark> before)
            throws RefusedException {
        if (closing) {
            throw new RefusedException(Refusal.STOPPING, "");
        }
        requireFinished(inputs);
        Set<FileIdentity> inUse = filesInUse();
        if (outputs.stream().anyMatch(file -> inUse.stream().anyMatch(file::contains))) {
            return Optional.empty();
        }
        // Another name wouldn't help.
        if (outputs.stream().anyMatch(file -> inUse.stream().anyMatch(used -> used.contains(file)))) {
            throw new RefusedException(Refusal.OUTPUT_IN_USE, output.toString());
        }
        ListedJob job = new ListedJob(
                lastNumber + 1, wish, output, List.copyOf(inputs.values()), outputs, before);
        job.prepared(task);
        boolean isItsTurn = hasFreeTurn() && firstWaiting().isEmpty();
        jobs.put(job.number(), job);
        lastNumber++;
        if (isItsTurn) {
            start(job);
        } else {
            save();
        }
        if (!isSaved && job.isWaiting()) {
            // Nobody knows the number yet, so it can be given to another job.
            jobs.remove(job.number());
            lastNumber--;
            throw new RefusedException(Refusal.LIST_NOT_SAVED, "");
        }
        LOG.info("Job {} was added.", job.number());
        return Optional.of(new Answer.Added(job.number(), output.toString(), textsOf(job.outputs()), job.status()));
    }

    /** The name the output would get if the job was added now. */
    Answer.Name freeName(List<String> inputs, String output, Settings settings) throws RefusedException {
        return new Answer.Name(
                firstFree(inputs, settings, fullPath(output), identitiesOf(inputs).values()).toString());
    }

    /** Checks a name that the user chose. */
    private void checkOutput(NewJob wish, Path output, Collection<FileIdentity> inputs) throws RefusedException {
        for (Path file : filesOf(wish.settings(), output)) {
            requireUnused(file, inputs);
        }
        List<Path> existing = existingFor(wish.inputs(), wish.settings(), output);
        if (existing.isEmpty()) {
            return;
        }
        if (wish.ifTaken() == IfTaken.REFUSE) {
            throw new RefusedException(Refusal.OUTPUT_EXISTS, existing.getFirst().toString());
        }
        requireReplaceable(existing, inputs);
        if (wish.settings() instanceof Settings.Streaming && !Files.isDirectory(output)) {
            throw new RefusedException(Refusal.NOT_A_FOLDER, output.toString());
        }
    }

    private void requireUnused(Path output, Collection<FileIdentity> inputs) throws RefusedException {
        FileIdentity identity = FileIdentity.of(output);
        if (inputs.contains(identity)) {
            throw new RefusedException(Refusal.OUTPUT_IS_INPUT, output.toString());
        }
        if (inputs.stream().anyMatch(identity::overlaps)) {
            throw new RefusedException(Refusal.INPUT_INSIDE_OUTPUT, output.toString());
        }
        if (filesInUse().stream().anyMatch(identity::overlaps)) {
            throw new RefusedException(Refusal.OUTPUT_IN_USE, output.toString());
        }
    }

    /** An existing file can also be the input, or in use, under another name. */
    private void requireReplaceable(List<Path> existing, Collection<FileIdentity> inputs)
            throws RefusedException {
        Set<FileIdentity> inUse = filesInUse();
        List<Path> folders = existing.stream().map(file -> file.toAbsolutePath().getParent()).distinct().toList();
        for (Path folder : folders) {
            // Such as the folder of a job for streaming.
            if (inUse.stream().anyMatch(used -> used.contains(FileIdentity.of(folder)))) {
                throw new RefusedException(Refusal.OUTPUT_IN_USE, folder.toString());
            }
        }
        refuse(Refusal.OUTPUT_IS_INPUT, SameFiles.anyOf(inputs, existing));
        refuse(Refusal.OUTPUT_IN_USE, SameFiles.anyOf(inUse, existing));
    }

    private static void refuse(Refusal reason, Optional<Path> file) throws RefusedException {
        if (file.isPresent()) {
            throw new RefusedException(reason, file.get().toString());
        }
    }

    /** What exists of the files that such a job would make. With FFmpeg options, these can be several. */
    private static List<Path> existingFor(List<String> inputs, Settings settings, Path output)
            throws RefusedException {
        Set<Path> existing = new LinkedHashSet<>(
                filesOf(settings, output).stream().filter(ServiceJobs::exists).toList());
        if (settings instanceof Settings.Options options) {
            try {
                existing.addAll(JobCommand.of(inputs.getFirst(), output, options, false).existingOutputs());
            } catch (IllegalArgumentException e) {
                throw new RefusedException(Refusal.INVALID, e.getMessage());
            } catch (UncheckedIOException e) {
                throw new RefusedException(
                        Refusal.INVALID, e.getMessage() + ". Allow listing it, or choose another folder.");
            }
        }
        return List.copyOf(existing);
    }

    /** The files or the folder that such a job makes. */
    private static List<Path> filesOf(Settings settings, Path output) throws RefusedException {
        try {
            return RecipeCommands.filesOf(settings, output);
        } catch (IllegalArgumentException e) {
            throw new RefusedException(Refusal.INVALID, e.getMessage());
        }
    }

    private static List<String> textsOf(List<Path> files) {
        return files.stream().map(Path::toString).toList();
    }

    /** By the name that the user gave, without addresses. */
    private static Map<String, FileIdentity> identitiesOf(List<String> inputs) throws RefusedException {
        Map<String, FileIdentity> identities = new LinkedHashMap<>();
        for (String input : inputs) {
            identityOf(input).ifPresent(identity -> identities.put(input, identity));
        }
        return identities;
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

        FFmpegTask make(Path output, boolean replace);
    }

    private TaskMaker makerFor(NewJob wish) throws RefusedException, InterruptedException {
        String input = wish.inputs().getFirst();
        return switch (wish.settings()) {
            case Settings.Codecs codecs -> {
                Optional<VideoEncoder> encoder = codecs.encodeOn() == EncodeOn.GRAPHICS_CARD
                        ? encoderOnCard(JobCommand.codecOf(codecs.picture())) : Optional.empty();
                // The others keep the colours of the film.
                Optional<VideoStream> film = codecs.picture() == Picture.H264
                        ? InputProbe.filmIn(inputs.read(input)) : Optional.empty();
                yield (output, replace) -> JobCommand.of(input, output, codecs, film, encoder, replace);
            }
            case Settings.Options options -> (output, replace) -> JobCommand.of(input, output, options, replace);
            case Settings.Streaming(EncodeOn encodeOn) -> {
                MediaInfo media = inputs.read(input);
                Optional<VideoEncoder> encoder = encodeOn == EncodeOn.GRAPHICS_CARD
                        ? encoderOnCard(VideoCodec.H264) : Optional.empty();
                yield (output, replace) -> JobCommand.streaming(input, media, output, encoder, replace);
            }
            case Settings.Audio _, Settings.OnePicture _, Settings.Pictures _, Settings.Trim _, Settings.Join _ ->
                    recipeMaker(wish);
        };
    }

    private TaskMaker recipeMaker(NewJob wish) throws RefusedException, InterruptedException {
        List<MediaInfo> media = readAll(wish.inputs());
        boolean hasPicture = InputProbe.filmIn(media.getFirst()).isPresent();
        Optional<VideoEncoder> encoder = wish.settings().encodeOn() == EncodeOn.GRAPHICS_CARD && hasPicture
                ? encoderOnCard(VideoCodec.H264) : Optional.empty();
        return (output, replace) -> {
            FFmpegCommand command = RecipeCommands.of(wish.settings(), media, output, encoder);
            return replace ? command.overwrite() : command;
        };
    }

    /** Each input once, even if it is wanted several times. */
    private List<MediaInfo> readAll(List<String> names) throws RefusedException, InterruptedException {
        Map<String, MediaInfo> known = new HashMap<>();
        for (String name : names) {
            if (!known.containsKey(name)) {
                known.put(name, readOneOf(names, name));
            }
        }
        return names.stream().map(known::get).toList();
    }

    /** With several inputs, the user must know which one can't be read. */
    private MediaInfo readOneOf(List<String> names, String name) throws RefusedException, InterruptedException {
        try {
            return inputs.read(name);
        } catch (RefusedException e) {
            Answer.Refused refused = e.answer();
            if (names.size() == 1 || refused.reason() != Refusal.UNREADABLE_INPUT) {
                throw e;
            }
            throw new RefusedException(refused.reason(), Locations.nameOf(name) + ": " + refused.detail());
        }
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

    private static FFmpegTask taskFor(TaskMaker maker, Path output, boolean replace) throws RefusedException {
        try {
            return maker.make(output, replace);
        } catch (IllegalArgumentException e) {
            throw new RefusedException(Refusal.INVALID, e.getMessage());
        }
    }

    private Path firstFree(
            List<String> inputs, Settings settings, Path wanted, Collection<FileIdentity> inputFiles)
            throws RefusedException {
        List<Path> inTheWay = existingFor(inputs, settings, wanted);
        // Another output among the options. A number in the name of this one wouldn't help, and the search never end.
        Optional<Path> always = existingFor(inputs, settings, NumberedNames.second(wanted)).stream()
                .filter(inTheWay::contains)
                .findFirst();
        if (always.isPresent()) {
            throw new RefusedException(Refusal.OUTPUT_EXISTS, always.get().toString());
        }
        Set<FileIdentity> taken = new HashSet<>(filesInUse());
        taken.addAll(inputFiles);
        return NumberedNames.firstFree(
                wanted,
                path -> !existingFor(inputs, settings, path).isEmpty()
                        || filesOf(settings, path).stream()
                                .map(FileIdentity::of)
                                .anyMatch(file -> taken.stream().anyMatch(file::contains)));
    }

    /** All that jobs read or write now or later. */
    private synchronized Set<FileIdentity> filesInUse() {
        return inUse().stream().flatMap(ListedJob::files).collect(Collectors.toSet());
    }

    /** The jobs that haven't finished, and those whose FFmpeg goes on, or may, although their service has ended. */
    private List<ListedJob> inUse() {
        return jobs.values().stream().filter(job -> job.isUnfinished() || job.mayBeWrittenByOther()).toList();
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
        return new Answer.JobList(
                run,
                jobs.values().stream().map(ListedJob::row).toList(),
                inUse().stream()
                        .filter(job -> !job.isWaiting())
                        .flatMap(job -> textsOf(job.outputs()).stream())
                        .toList(),
                interrupted,
                damagedList.map(Path::toString),
                isSaved);
    }

    synchronized Answer.JobDetails details(long number) throws RefusedException {
        ListedJob job = find(number);
        return new Answer.JobDetails(
                job.row(), job.wish().inputs(), job.output().toString(), textsOf(job.outputs()), job.wish().settings(),
                job.errors(), job.writer());
    }

    synchronized Answer.JobsStopping stop(long number) throws RefusedException {
        return stop(List.of(find(number)));
    }

    synchronized Answer.JobsStopping stopAll() {
        return stop(unfinished());
    }

    /** Saved before anyone is told, so that no job comes back that the user took off. If that fails, they are told. */
    private Answer.JobsStopping stop(List<ListedJob> chosen) {
        List<ListedJob> open = chosen.stream().filter(ListedJob::isUnfinished).toList();
        open.forEach(ListedJob::stop);
        int cancelled = Math.toIntExact(open.stream().filter(job -> job.status() == JobStatus.CANCELLED).count());
        dropOldest();
        return new Answer.JobsStopping(open.size() - cancelled, cancelled, save());
    }

    /** Takes the finished jobs off the list, except those whose file is still being written. */
    synchronized Answer.Cleared clear() {
        int before = jobs.size();
        jobs.values().removeIf(job -> !job.isUnfinished() && !job.isWrittenByOther());
        int kept = Math.toIntExact(jobs.values().stream().filter(job -> !job.isUnfinished()).count());
        return new Answer.Cleared(before - jobs.size(), kept, save());
    }

    /**
     * Takes and starts no more jobs from now on, and stops those that haven't finished. {@link #end()} and the end of
     * the engine must follow.
     *
     * @return how many jobs hadn't finished
     * @throws RefusedException if there are such jobs and they may not be stopped; then nothing changes
     */
    synchronized int beginClosing(boolean stopJobs) throws RefusedException {
        int open = unfinished().size();
        if (open > 0 && !stopJobs) {
            throw new RefusedException(Refusal.JOBS_UNFINISHED, String.valueOf(open));
        }
        startNoMore();
        stopAll();
        return open;
    }

    synchronized Answer.ServiceState state(int maxRunning, String ffmpegVersion) {
        List<ListedJob> open = unfinished();
        int waiting = Math.toIntExact(open.stream().filter(ListedJob::isWaiting).count());
        return new Answer.ServiceState(
                closing, open.size() - waiting, waiting, jobs.size() - open.size(), maxRunning, ffmpegVersion);
    }

    private List<ListedJob> unfinished() {
        return jobs.values().stream().filter(ListedJob::isUnfinished).toList();
    }

    private ListedJob find(long number) throws RefusedException {
        ListedJob job = jobs.get(number);
        if (job == null) {
            throw new RefusedException(Refusal.UNKNOWN_JOB, String.valueOf(number));
        }
        return job;
    }
}
