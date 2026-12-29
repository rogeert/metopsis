package com.metopsis.core;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;

/**
 * The entry point: an installed FFmpeg.
 *
 * <p>Create one with {@link #find()} or {@link #in(Path)} and keep it: it has no state that changes, so any number of
 * threads can share it.
 */
public final class FFmpeg {

    private final Path executable;
    private final String version;
    private final Prober prober;
    private final EncoderFinder encoders;

    private FFmpeg(BinaryFinder.Binaries binaries) {
        this.executable = binaries.ffmpeg();
        this.version = VersionCheck.check(binaries);
        this.prober = new Prober(binaries.ffprobe());
        this.encoders = new EncoderFinder(this::commandLine, EncoderFinder.LIMIT, GraphicsCards.ofThisComputer());
    }

    /**
     * Uses the FFmpeg in the folder that the environment variable {@code METOPSIS_FFMPEG_HOME} names or, if it isn't
     * set, the one on the {@code PATH}.
     *
     * @throws FFmpegUnavailableException if there is none, or it is older than 6.1 or doesn't work; also if the thread
     *     is interrupted meanwhile, and then it stays interrupted
     */
    public static FFmpeg find() {
        return new FFmpeg(BinaryFinder.find(System::getenv));
    }

    /**
     * Uses the FFmpeg in this folder, or in its {@code bin} folder.
     *
     * @throws FFmpegUnavailableException if there is none, or it is older than 6.1 or doesn't work; also if the thread
     *     is interrupted meanwhile, and then it stays interrupted
     */
    public static FFmpeg in(Path folder) {
        return new FFmpeg(BinaryFinder.in(folder));
    }

    /** The version as FFmpeg states it, such as {@code 9.1-essentials_build-www.gyan.dev}. */
    public String version() {
        return version;
    }

    /**
     * Finds out what is in a file.
     *
     * @throws FFmpegFailedException if ffprobe can't read it, or needs more than 30 seconds
     * @throws InterruptedException if the thread is interrupted; ffprobe is stopped first
     */
    public MediaInfo probe(Path file) throws InterruptedException {
        return prober.probe(Input.of(file));
    }

    /**
     * Finds out what is behind a URL, or anything else that FFmpeg can read. For files, use {@link #probe(Path)}.
     *
     * @throws FFmpegFailedException if ffprobe can't read it, or needs more than 30 seconds
     * @throws InterruptedException if the thread is interrupted; ffprobe is stopped first
     */
    public MediaInfo probe(String url) throws InterruptedException {
        return prober.probe(Input.of(url));
    }

    /**
     * The graphics card if it can encode this now, otherwise the processor. The code that uses the answer is the same
     * for both.
     *
     * <p>This takes about 0.2 seconds, because it encodes one picture to find out. Keep the answer instead of asking
     * for every film. It is no promise: the card can be busy later, or not take the size or the pixel format of a film.
     * That run then fails, and says what to do.
     *
     * <p>Metopsis can use NVIDIA cards, AMD cards on Windows (with FFmpeg 8.0 or newer) and Linux, and Macs with an
     * Apple chip. They encode {@link VideoCodec#H264} and {@link VideoCodec#H265}, and newer cards also {@link
     * VideoCodec#AV1}. For other codecs, the answer is the processor. {@link
     * Output#maxVideoKbps(int)} with AV1 works only on a card. If it is that for another reason, the log tells which.
     *
     * @throws InterruptedException if the thread is interrupted; FFmpeg is stopped first
     */
    public VideoEncoder graphicsCardOrProcessor(VideoCodec codec) throws InterruptedException {
        return encoders.graphicsCardOrProcessor(codec);
    }

    /**
     * The graphics card, if it can encode this now. Otherwise as {@link #graphicsCardOrProcessor(VideoCodec)}.
     *
     * @throws FFmpegFailedException if no graphics card can encode this now; the message says why
     * @throws IllegalArgumentException if Metopsis can't use a graphics card for this codec
     * @throws InterruptedException if the thread is interrupted; FFmpeg is stopped first
     */
    public VideoEncoder graphicsCard(VideoCodec codec) throws InterruptedException {
        return encoders.graphicsCard(codec);
    }

    /**
     * Runs a command, or makes an HLS package or previews, and waits for its end.
     *
     * @throws FFmpegFailedException if the run fails
     * @throws InterruptedException if the thread is interrupted; FFmpeg is stopped first
     * @throws IllegalArgumentException if the system can't pass on an argument, or if the settings of an HLS
     *     package don't fit the film
     * @throws IllegalStateException if the program is already exiting
     */
    public RunResult run(FFmpegTask task) throws InterruptedException {
        return run(task, progress -> {});
    }

    /**
     * Runs a command, or makes an HLS package or previews, and waits for its end, with progress.
     *
     * @param listener gets the progress about twice per second, on a thread of its own. If it is slow, it misses some
     *     updates, but gets the last one. If it fails, the run goes on
     * @throws FFmpegFailedException if the run fails
     * @throws InterruptedException if the thread is interrupted; FFmpeg is stopped first
     * @throws IllegalArgumentException if the system can't pass on an argument, or if the settings of an HLS
     *     package don't fit the film
     * @throws IllegalStateException if the program is already exiting
     */
    public RunResult run(FFmpegTask task, Consumer<Progress> listener) throws InterruptedException {
        return start(task, listener).awaitOrStop();
    }

    /**
     * Starts a command, an HLS package or previews in the background. Close the returned run when you are done with it.
     *
     * @throws FFmpegFailedException if an output exists and may not be replaced, or if the folder of an HLS package
     *     or of previews can't be used
     * @throws IllegalArgumentException if the system can't pass on an argument, or if the settings of an HLS
     *     package don't fit the film
     * @throws IllegalStateException if the program is already exiting
     */
    public FFmpegRun start(FFmpegTask task) {
        return start(task, progress -> {});
    }

    /**
     * Starts a command, an HLS package or previews in the background, with progress. Close the returned run when you
     * are done with it.
     *
     * @param listener gets the progress, as in {@link #run(FFmpegTask, Consumer)}
     * @throws FFmpegFailedException if an output exists and may not be replaced, or if the folder of an HLS package
     *     or of previews can't be used
     * @throws IllegalArgumentException if the system can't pass on an argument, or if the settings of an HLS
     *     package don't fit the film
     * @throws IllegalStateException if the program is already exiting
     */
    public FFmpegRun start(FFmpegTask task, Consumer<Progress> listener) {
        Objects.requireNonNull(listener, "listener");
        return switch (task) {
            case FFmpegCommand command -> {
                if (!command.overwrites()) {
                    requireNoOutput(command);
                }
                boolean cleansUp = command.deletesOutputOnFailure() && !command.overwrites();
                yield FFmpegRun.start(commandLine(command), listener, Expected.of(command, release()),
                        new OutputCleanup(cleansUp ? command.protectedOutputs() : List.of()));
            }
            case HlsPackage hls -> startPackage(hls.plan(), listener);
            case SeekBarPreviews previews -> startPreviews(previews.plan(), listener);
        };
    }

    /** FFmpeg itself keeps only a single file, and only if it isn't one of a series. */
    private void requireNoOutput(FFmpegCommand command) {
        try {
            List<Path> existing = command.existingOutputs();
            if (!existing.isEmpty()) {
                throw notStarted(command, existsAlready(existing), null);
            }
        } catch (UncheckedIOException e) {
            throw notStarted(command, e.getMessage() + ", so nothing was written.\nAllow this program to list the"
                    + " folder, or call overwrite() on the command if files there may be replaced.", e);
        }
    }

    private static String existsAlready(List<Path> files) {
        int others = files.size() - 1;
        String first = files.getFirst().toAbsolutePath().toString();
        if (others == 0) {
            return first + " already exists, so nothing was written.\nCall overwrite() on the command to replace it, or"
                    + " choose another output.";
        }
        return first + " already exists, and so " + (others == 1 ? "does 1 more file" : "do " + others + " more files")
                + ". Nothing was written.\nCall overwrite() on the command to replace them, or choose another output.";
    }

    private FFmpegFailedException notStarted(FFmpegCommand command, String message, Exception cause) {
        return new FFmpegFailedException(message, OptionalInt.empty(), List.of(), commandLine(command), cause);
    }

    private FFmpegRun startPackage(HlsPlan plan, Consumer<Progress> listener) {
        List<String> commandLine = commandLine(plan.command());
        plan.film().ifPresent(film -> HdrFormat.warnAbout(film, plan.folder()));
        return startInFolder(commandLine, listener, Expected.of(plan, release()),
                () -> plan.settings().addsToExisting() ? HlsAddition.prepare(plan) : HlsNewPackage.prepare(plan));
    }

    private FFmpegRun startPreviews(SeekBarPlan plan, Consumer<Progress> listener) {
        List<String> commandLine = commandLine(plan.command());
        HdrFormat.warnAbout(plan.video(), plan.folder());
        return startInFolder(commandLine, listener, Expected.NOTHING, () -> SeekBarCompletion.prepare(plan));
    }

    /** Makes a folder ready, and returns what completes it after the run. */
    @FunctionalInterface
    private interface FolderPreparation {

        FolderCompletion prepare() throws UnusableFolderException;
    }

    private static FFmpegRun startInFolder(
            List<String> commandLine, Consumer<Progress> listener, Expected expected,
            FolderPreparation preparation) {
        FolderCompletion completion;
        try {
            completion = preparation.prepare();
        } catch (UnusableFolderException e) {
            throw new FFmpegFailedException(e.getMessage(), OptionalInt.empty(), List.of(), commandLine, e);
        }
        try {
            FFmpegRun run = FFmpegRun.start(commandLine, listener, expected, completion);
            completion.lock().isWrittenBy(run.handle());
            return run;
        } catch (RuntimeException e) {
            completion.close();
            throw e;
        }
    }

    private Optional<Version> release() {
        return Version.parse(version);
    }

    private List<String> commandLine(FFmpegCommand command) {
        List<String> commandLine = new ArrayList<>(List.of(executable.toString()));
        commandLine.addAll(command.arguments());
        return List.copyOf(commandLine);
    }
}
