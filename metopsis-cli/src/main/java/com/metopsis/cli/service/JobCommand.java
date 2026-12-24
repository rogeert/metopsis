package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
import com.metopsis.core.AudioCodec;
import com.metopsis.core.FFmpegCommand;
import com.metopsis.core.HlsPackage;
import com.metopsis.core.Input;
import com.metopsis.core.MediaInfo;
import com.metopsis.core.Output;
import com.metopsis.core.PixelFormat;
import com.metopsis.core.VideoCodec;
import com.metopsis.core.VideoEncoder;
import com.metopsis.core.VideoFilter;
import com.metopsis.core.VideoStream;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Turns the choices of a person into a command for FFmpeg. */
final class JobCommand {

    /** The first real picture, not a cover; and all sound. The question mark allows inputs without them. */
    private static final String FIRST_PICTURE = "0:V:0?";
    private static final String ALL_SOUND = "0:a?";

    private static final String MAP = "-map";
    private static final String INPUT = "-i";
    private static final String FILE_PROTOCOL = "file:";

    /** Most players need even sides. */
    private static final VideoFilter EVEN_SIZE = VideoFilter.of("scale=trunc(iw/2)*2:trunc(ih/2)*2");

    /** Limits the shorter side, whichever it is, and lets FFmpeg calculate the other one (-2: even). */
    private static final VideoFilter PHONE_SIZE = VideoFilter.of("scale='if(gt(iw,ih),-2,trunc(min(720,iw)/2)*2)'"
            + ":'if(gt(iw,ih),trunc(min(720,ih)/2)*2,-2)'");

    /** Apple's players only accept H.265 in an MP4 under this name. */
    private static final String VIDEO_TAG = "-tag:v";
    private static final String APPLE_H265 = "hvc1";

    /** At a low rate, FFmpeg 9.1 never finishes some recordings of a voice in AAC. */
    private static final int USUAL_SAMPLE_RATE = 48_000;

    private JobCommand() {}

    /** The codec of an encoded picture. */
    static VideoCodec codecOf(Picture picture) {
        return switch (picture) {
            case H264 -> VideoCodec.H264;
            case H265 -> VideoCodec.H265;
            case COPY, NONE -> throw new IllegalArgumentException(picture + " isn't encoded.");
        };
    }

    /**
     * @param film the picture of the input; empty if it has none or it isn't known
     * @param card empty for the processor
     */
    static FFmpegCommand of(
            String input,
            Path output,
            Settings.Codecs codecs,
            Optional<VideoStream> film,
            Optional<VideoEncoder> card,
            boolean replace) {
        return orReplace(FFmpegCommand.of(inputOf(input), outputOf(output, codecs, film, card)), replace);
    }

    /** @throws IllegalArgumentException if FFmpeg options can't be used; the message says which */
    static FFmpegCommand of(String input, Path output, Settings.Options options, boolean replace) {
        return orReplace(rawCommand(input, output, options.arguments()), replace);
    }

    /**
     * A folder for streaming.
     *
     * @param card empty for the processor
     * @throws IllegalArgumentException if the input has no picture or the folder can't be used; the message says why
     */
    static HlsPackage streaming(
            String input, MediaInfo media, Path folder, Optional<VideoEncoder> card, boolean replace) {
        if (media.videoStreams().stream().allMatch(VideoStream::isCoverArt)) {
            throw new IllegalArgumentException("The input has no picture, so there is no film for streaming.");
        }
        HlsPackage onProcessor = HlsPackage.of(inputOf(input), media, folder).withoutUnsupportedSubtitles();
        HlsPackage hls = card.map(onProcessor::videoEncoder).orElse(onProcessor);
        return replace ? hls.overwrite() : hls;
    }

    private static FFmpegCommand orReplace(FFmpegCommand command, boolean replace) {
        return replace ? command.overwrite() : command;
    }

    private static Input inputOf(String input) {
        return Locations.isAddress(input) ? Input.of(input) : Input.of(Path.of(input));
    }

    private static FFmpegCommand rawCommand(String input, Path output, List<String> options) {
        List<String> arguments = new ArrayList<>();
        arguments.add(INPUT);
        arguments.add(Locations.isAddress(input) ? input : FILE_PROTOCOL + input);
        arguments.addAll(options);
        // FFmpeg finds the folder of a playlist only with this separator.
        arguments.add(FILE_PROTOCOL + output.toString().replace(File.separatorChar, '/'));
        return FFmpegCommand.raw(arguments.toArray(String[]::new));
    }

    private static Output outputOf(
            Path file, Settings.Codecs codecs, Optional<VideoStream> film, Optional<VideoEncoder> card) {
        Output output = Output.of(file);
        if (codecs.picture() != Picture.NONE) {
            output = withPicture(output.option(MAP, FIRST_PICTURE), codecs, film, card);
        }
        if (codecs.sound() != Sound.NONE) {
            output = withSound(output.option(MAP, ALL_SOUND), codecs.sound());
        }
        return output;
    }

    private static Output withPicture(
            Output output, Settings.Codecs codecs, Optional<VideoStream> film, Optional<VideoEncoder> card) {
        VideoFilter size = codecs.size() == PictureSize.PHONE ? PHONE_SIZE : EVEN_SIZE;
        return switch (codecs.picture()) {
            case H264 -> inOrdinaryColours(encodedBy(card, output, VideoCodec.H264).videoFilter(size), film)
                    .crf(h264Crf(codecs.quality()))
                    .pixelFormat(PixelFormat.YUV420P);
            case H265 -> encodedBy(card, output, VideoCodec.H265)
                    .crf(h265Crf(codecs.quality()))
                    .videoFilter(size)
                    .option(VIDEO_TAG, APPLE_H265);
            case COPY -> output.copyVideo();
            case NONE -> output;
        };
    }

    /** After the size, because it is slow. */
    private static Output inOrdinaryColours(Output output, Optional<VideoStream> film) {
        return film.map(VideoFilter::hdrToSdr).map(output::videoFilter).orElse(output);
    }

    private static Output encodedBy(Optional<VideoEncoder> card, Output output, VideoCodec codec) {
        return card.map(encoder -> output.videoEncoder(encoder)).orElseGet(() -> output.videoCodec(codec));
    }

    private static Output withSound(Output output, Sound sound) {
        return switch (sound) {
            case AAC -> output.audioCodec(AudioCodec.AAC).audioSampleRate(USUAL_SAMPLE_RATE);
            case OPUS -> output.audioCodec(AudioCodec.OPUS);
            case FLAC -> output.audioCodec(AudioCodec.FLAC);
            case COPY -> output.copyAudio();
            case NONE -> output;
        };
    }

    private static int h264Crf(Quality quality) {
        return switch (quality) {
            case HIGH -> 18;
            case NORMAL -> 23;
            case SMALL -> 28;
        };
    }

    private static int h265Crf(Quality quality) {
        return switch (quality) {
            case HIGH -> 20;
            case NORMAL -> 25;
            case SMALL -> 30;
        };
    }
}
