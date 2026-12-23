package com.metopsis.core;

import java.time.Duration;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Finds out whether the graphics card can encode. FFmpeg's list doesn't tell, so it encodes one picture. */
final class EncoderFinder {

    private static final Logger LOG = LoggerFactory.getLogger(EncoderFinder.class);

    /** It usually takes 0.2 seconds. A card that needs this long is of no use. */
    static final Duration LIMIT = Duration.ofSeconds(10);

    private static final String GENERATED = "lavfi";
    private static final String BLACK_PICTURE = "color=black:s=256x256";
    private static final String ONE = "1";

    private final Function<FFmpegCommand, List<String>> commandLine;
    private final Duration limit;

    /** @param commandLine turns a command into what is run, so that tests can use another program */
    EncoderFinder(Function<FFmpegCommand, List<String>> commandLine, Duration limit) {
        this.commandLine = commandLine;
        this.limit = limit;
    }

    VideoEncoder graphicsCardOrProcessor(VideoCodec codec) throws InterruptedException {
        if (!VideoEncoder.isForGraphicsCards(codec)) {
            return VideoEncoder.onProcessor(codec);
        }
        try {
            return graphicsCard(codec);
        } catch (FFmpegFailedException e) {
            LOG.info("The processor encodes {}. {}", codec, e.getMessage());
            return VideoEncoder.onProcessor(codec);
        }
    }

    VideoEncoder graphicsCard(VideoCodec codec) throws InterruptedException {
        VideoEncoder card = VideoEncoder.onGraphicsCard(codec);
        List<String> trial = commandLine.apply(trialOf(card));
        ProcessExit exit;
        try {
            exit = CapturedProcess.run(trial, limit).exit();
        } catch (TimeoutException e) {
            throw new FFmpegFailedException(
                    "The graphics card did not encode a picture within " + limit.toSeconds()
                            + " seconds.\nClose programs that use it, or encode on the processor.",
                    OptionalInt.empty(), List.of(), trial, e);
        }
        if (!exit.isClean()) {
            throw new FFmpegFailedException(
                    FailureAdvice.withErrors(
                            "No graphics card can encode " + codec + " now.", exit.errors(),
                            "Metopsis can use NVIDIA cards. Update the driver, or use graphicsCardOrProcessor(...)."),
                    OptionalInt.of(exit.code()), exit.errors(), trial);
        }
        return card;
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
