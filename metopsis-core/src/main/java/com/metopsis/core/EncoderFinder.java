package com.metopsis.core;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Finds out whether the graphics card can encode. FFmpeg's list doesn't tell, so it encodes one picture. */
final class EncoderFinder {

    private static final Logger LOG = LoggerFactory.getLogger(EncoderFinder.class);

    /** It usually takes 0.2 seconds. A card that needs this long is of no use. */
    static final Duration LIMIT = Duration.ofSeconds(10);

    /** What FFmpeg logs, and nothing more, if the encoder has no such option. */
    private static final String UNUSED_OPTION = "has not been used for any stream";
    private static final String TOO_OLD_FOR_AMD = "FFmpeg can place key frames on AMD's cards only since version 8.0.";

    /** The computer has no such card, or not its driver, or FFmpeg was built without it. */
    private static final Pattern NOT_THERE =
            Pattern.compile("Cannot load .*cuda|CUDA_ERROR_NO_DEVICE|DLL .* failed to open|Unknown encoder");

    private static final String GENERATED = "lavfi";
    private static final String BLACK_PICTURE = "color=black:s=640x360";
    private static final String ONE = "1";

    private final Function<FFmpegCommand, List<String>> commandLine;
    private final Duration limit;
    private final GraphicsCards cards;

    /** @param commandLine turns a command into what is run, so that tests can use another program */
    EncoderFinder(Function<FFmpegCommand, List<String>> commandLine, Duration limit, GraphicsCards cards) {
        this.commandLine = commandLine;
        this.limit = limit;
        this.cards = cards;
    }

    VideoEncoder graphicsCardOrProcessor(VideoCodec codec) throws InterruptedException {
        if (!GraphicsCards.areUsedFor(codec)) {
            return VideoEncoder.onProcessor(codec);
        }
        try {
            return graphicsCard(codec);
        } catch (FFmpegFailedException e) {
            LOG.info("The processor encodes {}. {}", codec, e.getMessage());
            return VideoEncoder.onProcessor(codec);
        }
    }

    /**
     * The first one that works.
     *
     * @throws FFmpegFailedException for a card that this computer seems to have, if there is one; the others are
     *     suppressed exceptions in it
     */
    VideoEncoder graphicsCard(VideoCodec codec) throws InterruptedException {
        if (!GraphicsCards.areUsedFor(codec)) {
            throw new IllegalArgumentException("Metopsis can encode " + VideoCodec.namesWhere(GraphicsCards::areUsedFor)
                    + " on the graphics card, but not " + codec + ". Use videoCodec(...) for it.");
        }
        List<FFmpegFailedException> failures = new ArrayList<>();
        for (VideoEncoder card : cards.encodersFor(codec)) {
            Optional<FFmpegFailedException> failure = tryOut(card);
            if (failure.isEmpty()) {
                failures.stream().filter(EncoderFinder::isForThisComputer).forEach(problem -> LOG.warn(
                        "{} encodes {}, because another graphics card failed. {}", card, codec, problem.getMessage()));
                return card;
            }
            failures.add(failure.get());
        }
        if (failures.isEmpty()) {
            throw new FFmpegFailedException(
                    "Apple's chips can't encode " + codec + ".\nChoose H264 or H265, or use"
                            + " graphicsCardOrProcessor(...).",
                    OptionalInt.empty(), List.of(), List.of());
        }
        FFmpegFailedException shown = failures.stream()
                .filter(EncoderFinder::isForThisComputer)
                .findFirst()
                .orElseGet(failures::getLast);
        failures.stream().filter(failure -> failure != shown).forEach(shown::addSuppressed);
        throw shown;
    }

    /** Whether the failure is of a card that seems to be there. */
    private static boolean isForThisComputer(FFmpegFailedException failure) {
        return failure.errors().stream().noneMatch(NOT_THERE.asPredicate());
    }

    private Optional<FFmpegFailedException> tryOut(VideoEncoder card) throws InterruptedException {
        List<String> trial = commandLine.apply(trialOf(card));
        CapturedProcess process;
        try {
            process = CapturedProcess.run(trial, limit);
        } catch (TimeoutException e) {
            return Optional.of(new FFmpegFailedException(
                    "The graphics card did not encode a picture within " + limit.toSeconds()
                            + " seconds.\nClose programs that use it, or encode on the processor.",
                    OptionalInt.empty(), List.of(), trial, e));
        }
        ProcessExit exit = process.exit();
        if (!exit.isClean()) {
            return Optional.of(new FFmpegFailedException(
                    FailureAdvice.messageOfTrial(card.codec(), exit.errors()),
                    OptionalInt.of(exit.code()), exit.errors(), trial));
        }
        String keyFrames = Flag.FULL_KEY_FRAMES_OF_AMF.text().substring(Arguments.OPTION_PREFIX.length());
        if (process.log().stream().map(LogLine::text)
                .anyMatch(line -> line.contains(keyFrames) && line.contains(UNUSED_OPTION))) {
            return Optional.of(new FFmpegFailedException(
                    TOO_OLD_FOR_AMD + "\nInstall a newer one, or encode on the processor.",
                    OptionalInt.empty(), exit.errors(), trial));
        }
        return Optional.empty();
    }

    static FFmpegCommand trialOf(VideoEncoder card) {
        return FFmpegCommand.of(
                Input.of(BLACK_PICTURE).option(Flag.FORMAT.text(), GENERATED),
                Output.of(Arguments.STANDARD_STREAM)
                        .videoEncoder(card)
                        .pixelFormat(PixelFormat.YUV420P)
                        .option(Flag.VIDEO_FRAMES.text(), ONE)
                        .option(Flag.FORMAT.text(), Arguments.NULL_FORMAT));
    }
}
