package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.EncodeOn;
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
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Turns what a person wants into tasks for the engine. Reads the inputs and asks the graphics card where needed. */
final class JobTasks {

    private static final Logger LOG = LoggerFactory.getLogger(JobTasks.class);

    private final InputProbe inputs;
    private final GraphicsCard card;

    /** Finds the encoder of the graphics card, or fails. */
    interface GraphicsCard {

        VideoEncoder encoderFor(VideoCodec codec) throws InterruptedException;
    }

    /** Makes the task once the name of the output is known. */
    interface Maker {

        FFmpegTask make(Path output, boolean replace);
    }

    JobTasks(InputProbe inputs, GraphicsCard card) {
        this.inputs = inputs;
        this.card = card;
    }

    Maker makerFor(NewJob wish) throws RefusedException, InterruptedException {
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

    private Maker recipeMaker(NewJob wish) throws RefusedException, InterruptedException {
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

    static FFmpegTask taskFor(Maker maker, Path output, boolean replace) throws RefusedException {
        try {
            return maker.make(output, replace);
        } catch (IllegalArgumentException e) {
            throw new RefusedException(Refusal.INVALID, e.getMessage());
        }
    }
}
