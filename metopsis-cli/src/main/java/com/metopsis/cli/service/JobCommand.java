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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Turns the choices of a person into a command for FFmpeg. */
final class JobCommand {

    /** The first real picture, not a cover; and all sound. The question mark allows inputs without them. */
    private static final String FIRST_PICTURE = "0:V:0?";
    private static final String ALL_SOUND = "0:a?";

    private static final String MAP = "-map";
    private static final String FILTER = "-vf";
    private static final String INPUT = "-i";
    private static final String FILE_PROTOCOL = "file:";

    /** Most players need even sides. */
    private static final String EVEN_SIZE = "scale=trunc(iw/2)*2:trunc(ih/2)*2";

    /** Limits the shorter side, whichever it is, and lets FFmpeg calculate the other one (-2: even). */
    private static final String PHONE_SIZE = "scale='if(gt(iw,ih),-2,trunc(min(720,iw)/2)*2)'"
            + ":'if(gt(iw,ih),trunc(min(720,ih)/2)*2,-2)'";

    /** Apple's players only accept H.265 in an MP4 under this name. */
    private static final String VIDEO_TAG = "-tag:v";
    private static final String APPLE_H265 = "hvc1";

    private JobCommand() {}

    static FFmpegCommand of(String input, Path output, Settings.Codecs codecs, boolean replace) {
        return orReplace(FFmpegCommand.of(inputOf(input), outputOf(output, codecs)), replace);
    }

    /** @throws IllegalArgumentException if FFmpeg options can't be used; the message says which */
    static FFmpegCommand of(String input, Path output, Settings.Options options, boolean replace) {
        return orReplace(rawCommand(input, output, options.arguments()), replace);
    }

    /**
     * A folder for streaming.
     *
     * @throws IllegalArgumentException if the input has no picture or the folder can't be used; the message says why
     */
    static HlsPackage streaming(String input, MediaInfo media, Path folder, boolean replace) {
        HlsPackage hls = HlsPackage.of(inputOf(input), media, folder).withoutUnsupportedSubtitles();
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
        arguments.add(FILE_PROTOCOL + output);
        return FFmpegCommand.raw(arguments.toArray(String[]::new));
    }

    private static Output outputOf(Path file, Settings.Codecs codecs) {
        Output output = Output.of(file);
        if (codecs.picture() != Picture.NONE) {
            output = withPicture(output.option(MAP, FIRST_PICTURE), codecs);
        }
        if (codecs.sound() != Sound.NONE) {
            output = withSound(output.option(MAP, ALL_SOUND), codecs.sound());
        }
        return output;
    }

    private static Output withPicture(Output output, Settings.Codecs codecs) {
        String size = codecs.size() == PictureSize.PHONE ? PHONE_SIZE : EVEN_SIZE;
        return switch (codecs.picture()) {
            case H264 -> output.videoCodec(VideoCodec.H264)
                    .crf(h264Crf(codecs.quality()))
                    .pixelFormat(PixelFormat.YUV420P)
                    .option(FILTER, size);
            case H265 -> output.videoCodec(VideoCodec.H265)
                    .crf(h265Crf(codecs.quality()))
                    .option(FILTER, size)
                    .option(VIDEO_TAG, APPLE_H265);
            case COPY -> output.copyVideo();
            case NONE -> output;
        };
    }

    private static Output withSound(Output output, Sound sound) {
        return switch (sound) {
            case AAC -> output.audioCodec(AudioCodec.AAC);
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
