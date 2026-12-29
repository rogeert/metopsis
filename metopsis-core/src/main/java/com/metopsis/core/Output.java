package com.metopsis.core;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A file or URL that FFmpeg writes, with the settings that apply to it.
 *
 * <p>Outputs are immutable: every method returns a new one. The order of the calls doesn't matter, except for the
 * maps, which set the order of the streams in the file, and for the filters. Settings that don't fit together are
 * rejected by {@link FFmpegCommand#of(Input, Output, Output...)}.
 */
public final class Output {

    private static final String COPY = "copy";
    private static final int FIRST_INPUT = 0;

    /** Settings that need the video to be encoded, with the names of their methods for error messages. */
    private static final Map<Flag, String> VIDEO_ENCODING = Map.of(
            Flag.CRF, "crf",
            Flag.PRESET, "preset",
            Flag.VIDEO_BITRATE, "videoKbps",
            Flag.HIGHEST_RATE, "maxVideoKbps",
            Flag.PIXEL_FORMAT, "pixelFormat",
            Flag.FRAME_RATE, "frameRate",
            Flag.VIDEO_FILTER, "videoFilter or maxPictureSize");

    private static final int HIGHEST_FRAME_RATE = 1000;

    /** How much of the highest bitrate a player must hold. */
    private static final int BUFFER_SECONDS = 2;

    /**
     * FFmpeg uses only the last of the filters, also if it is for one track, and applies the size after them. With a
     * slash, it reads the filter from a file. Not those for sound.
     */
    private static final Pattern SETS_VIDEO_FILTER = Pattern.compile("-/?(vf|s|filter)(:(?!a).*)?");

    private static final Pattern SETS_VIDEO_TAG = Pattern.compile("-(vtag|tag(:v.*)?)");

    /** Settings that need the audio to be encoded, with the names of their methods for error messages. */
    private static final Map<Flag, String> AUDIO_ENCODING = Map.of(
            Flag.AUDIO_BITRATE, "audioKbps",
            Flag.AUDIO_CHANNELS, "audioChannels",
            Flag.AUDIO_SAMPLE_RATE, "audioSampleRate",
            Flag.AUDIO_FILTER, "audioFilter");

    /** As for the video. */
    private static final Pattern SETS_AUDIO_FILTER = Pattern.compile("-/?(af|filter(:a.*)?)");

    private final String target;
    private final List<StreamMap> maps;
    private final VideoEncoder videoEncoder;
    private final AudioCodec audioCodec;
    private final Map<Flag, String> settings;
    private final List<String> options;

    private Output(
            String target,
            List<StreamMap> maps,
            VideoEncoder videoEncoder,
            AudioCodec audioCodec,
            Map<Flag, String> settings,
            List<String> options) {
        this.target = target;
        this.maps = maps;
        this.videoEncoder = videoEncoder;
        this.audioCodec = audioCodec;
        this.settings = settings;
        this.options = options;
    }

    /** Writes a file. */
    public static Output of(Path file) {
        return to(Arguments.portableFile(file));
    }

    /** Writes to a URL, or anything else that FFmpeg accepts as an output. For files, use {@link #of(Path)}. */
    public static Output of(String url) {
        return to(Arguments.requireText(url, "The output"));
    }

    private static Output to(String target) {
        return new Output(target, List.of(), null, null, Map.of(), List.of());
    }

    /**
     * Encodes the video with this codec. {@link VideoCodec#H265} in an MP4 or MOV file gets the name {@code hvc1},
     * which players of Apple need, unless {@code option("-tag:v", ...)} sets another.
     */
    public Output videoCodec(VideoCodec codec) {
        return videoEncoder(VideoEncoder.onProcessor(codec));
    }

    /**
     * Encodes the video on the graphics card or the processor, as {@link FFmpeg#graphicsCardOrProcessor(VideoCodec)} or
     * {@link FFmpeg#graphicsCard(VideoCodec)} found out. On the processor, this is the same as {@link
     * #videoCodec(VideoCodec)}.
     *
     * <p>Many cards make H.264 only with 8 bits, so a film with 10 bits also needs {@code pixelFormat(YUV420P)}.
     */
    public Output videoEncoder(VideoEncoder encoder) {
        return withVideo(encoder, encoder.toString());
    }

    /**
     * Encodes the video with an encoder that {@link VideoCodec} doesn't have.
     *
     * @param ffmpegName its name in {@code ffmpeg -encoders}, such as {@code h264_qsv}
     */
    public Output videoEncoder(String ffmpegName) {
        return withVideo(null, Arguments.requireText(ffmpegName, "The video encoder"));
    }

    /** Copies the video as it is: fast, and without loss of quality. */
    public Output copyVideo() {
        return withVideo(null, COPY);
    }

    /**
     * Sets a constant quality; lower is better and gives larger files. Only for {@link VideoCodec#H264} and {@link
     * VideoCodec#H265} (0 to 51), and {@link VideoCodec#VP9} and {@link VideoCodec#AV1} (0 to 63). On the graphics
     * card, it goes from 1 to 51.
     */
    public Output crf(int quality) {
        return with(Flag.CRF, Integer.toString(Arguments.requireAtLeast(0, quality, "The quality")));
    }

    /** Trades encoding time against file size. Only for {@link VideoCodec#H264} and {@link VideoCodec#H265}. */
    public Output preset(Preset preset) {
        return with(Flag.PRESET, preset.ffmpegName());
    }

    /** Sets the average video bitrate. Use this or {@link #crf(int)}, not both. */
    public Output videoKbps(int kilobitsPerSecond) {
        return with(Flag.VIDEO_BITRATE, kilobits(kilobitsPerSecond, "The video bitrate"));
    }

    /**
     * Limits the video bitrate, for example to what a connection allows. It can be higher for a moment, but not over
     * two seconds. Use it with {@link #crf(int)}: scenes that need less get less. AMD cards and Apple chips can't
     * combine the two. They then take an average of two thirds of the limit instead of the quality.
     *
     * <p>Only for {@link VideoCodec#H264} and {@link VideoCodec#H265}, and for {@link VideoCodec#AV1} on a graphics
     * card.
     */
    public Output maxVideoKbps(int kilobitsPerSecond) {
        return with(Flag.HIGHEST_RATE, kilobits(kilobitsPerSecond, "The highest video bitrate"))
                .with(Flag.RATE_BUFFER, kilobits(Math.multiplyExact(BUFFER_SECONDS, kilobitsPerSecond), "The buffer"));
    }

    /** Sets how the pixels are stored. {@link PixelFormat#YUV420P} plays everywhere. */
    public Output pixelFormat(PixelFormat format) {
        return with(Flag.PIXEL_FORMAT, format.ffmpegName());
    }

    /**
     * Makes the picture smaller if it doesn't fit in this box. It keeps its shape and is never made larger. For an
     * upright film the box is turned, so the order of the two numbers doesn't matter. In 1280 and 720, a film of
     * 1920 x 800 gets 1280 x 534. Width and height become even, and the pixels square.
     *
     * <p>The same as {@code videoFilter(VideoFilter.maxSize(longSide, shortSide))}, so it doesn't replace an earlier
     * size or filter.
     *
     * @throws IllegalArgumentException if a side is below 16
     */
    public Output maxPictureSize(int longSide, int shortSide) {
        return videoFilter(VideoFilter.maxSize(longSide, shortSide));
    }

    /**
     * Changes the picture, after the filters that are already there. It can't be used with {@code -vf}, {@code
     * -filter:v} or {@code -s} of your own, because FFmpeg would ignore one of them or change their order.
     */
    public Output videoFilter(VideoFilter filter) {
        return with(Flag.VIDEO_FILTER, filter.after(settings.getOrDefault(Flag.VIDEO_FILTER, "")));
    }

    /**
     * Gives the video a steady frame rate, such as 25 or {@code 30000 / 1001.0}. Pictures are repeated or left out for
     * that; the speed and the sound stay the same.
     *
     * @throws IllegalArgumentException if it isn't above 0 and at most 1000
     */
    public Output frameRate(double picturesPerSecond) {
        if (!(picturesPerSecond > 0 && picturesPerSecond <= HIGHEST_FRAME_RATE)) {
            throw new IllegalArgumentException("The frame rate must be above 0 and at most "
                    + HIGHEST_FRAME_RATE + ", but is " + picturesPerSecond + ".");
        }
        return with(Flag.FRAME_RATE, BigDecimal.valueOf(picturesPerSecond).stripTrailingZeros().toPlainString());
    }

    /** Encodes the audio with this codec. */
    public Output audioCodec(AudioCodec codec) {
        return withAudio(codec, codec.encoder());
    }

    /**
     * Encodes the audio with an encoder that {@link AudioCodec} doesn't have.
     *
     * @param ffmpegName its name in {@code ffmpeg -encoders}, such as {@code libfdk_aac}
     */
    public Output audioEncoder(String ffmpegName) {
        return withAudio(null, Arguments.requireText(ffmpegName, "The audio encoder"));
    }

    /** Copies the audio as it is: fast, and without loss of quality. */
    public Output copyAudio() {
        return withAudio(null, COPY);
    }

    /**
     * Sets the audio bitrate. Not for the lossless codecs. For mono in AAC, choose at most 128 and a sample rate of
     * 44100 or 48000: FFmpeg 9.1 never finishes some recordings of voices if it gets about four bits for each sample.
     */
    public Output audioKbps(int kilobitsPerSecond) {
        return with(Flag.AUDIO_BITRATE, kilobits(kilobitsPerSecond, "The audio bitrate"));
    }

    /** Mixes the audio to this many channels: 1 is mono, 2 is stereo. */
    public Output audioChannels(int channels) {
        return with(
                Flag.AUDIO_CHANNELS,
                Integer.toString(Arguments.requireAtLeast(1, channels, "The number of channels")));
    }

    /** Sets the audio sample rate, such as 48000. */
    public Output audioSampleRate(int hertz) {
        return with(
                Flag.AUDIO_SAMPLE_RATE, Integer.toString(Arguments.requireAtLeast(1, hertz, "The sample rate")));
    }

    /**
     * Changes the sound, after the filters that are already there. It can't be used with {@code -af} or {@code
     * -filter:a} of your own, because FFmpeg would ignore one of them.
     */
    public Output audioFilter(AudioFilter filter) {
        return with(Flag.AUDIO_FILTER, filter.after(settings.getOrDefault(Flag.AUDIO_FILTER, "")));
    }

    /** Converts the subtitles to this format. Subtitles made of pictures can only be copied. */
    public Output subtitleCodec(SubtitleCodec codec) {
        String encoder = codec.encoder()
                .orElseThrow(() -> new IllegalArgumentException(
                        "FFmpeg can't convert subtitles to " + codec + ". Use copySubtitles() to keep them."));
        return with(Flag.SUBTITLE_CODEC, encoder);
    }

    /** Copies the subtitles as they are. */
    public Output copySubtitles() {
        return with(Flag.SUBTITLE_CODEC, COPY);
    }

    /** Takes all streams of this type from the first input. The run fails if there are none. */
    public Output map(StreamType type) {
        return map(FIRST_INPUT, type);
    }

    /**
     * Takes all streams of this type from one of the inputs. The run fails if there are none.
     *
     * @param input the position of the input in the command, counted from 0
     */
    public Output map(int input, StreamType type) {
        return withMap(new StreamMap(input, type.specifier(), type == StreamType.SUBTITLE, false));
    }

    /** Whether subtitles were chosen for it. FFmpeg can also choose some by itself. */
    boolean choosesSubtitles() {
        return maps.stream().anyMatch(StreamMap::areSubtitles) || settings.containsKey(Flag.SUBTITLE_CODEC);
    }

    /** Takes exactly this stream, which was probed from the first input. */
    public Output map(MediaStream stream) {
        return map(FIRST_INPUT, stream);
    }

    /**
     * Takes exactly this stream, which was probed from one of the inputs. Metopsis can't check that it was that one.
     *
     * @param input the position of the input in the command, counted from 0
     */
    public Output map(int input, MediaStream stream) {
        return withMap(new StreamMap(
                input, Integer.toString(stream.index()), stream instanceof SubtitleStream, false));
    }

    /** Takes all streams of this type from the first input, if it has any. Needs a {@code map} next to it. */
    public Output mapIfPresent(StreamType type) {
        return mapIfPresent(FIRST_INPUT, type);
    }

    /**
     * Takes all streams of this type from one of the inputs, if it has any. Needs a {@code map} next to it.
     *
     * @param input the position of the input in the command, counted from 0
     */
    public Output mapIfPresent(int input, StreamType type) {
        return withMap(new StreamMap(input, type.specifier(), type == StreamType.SUBTITLE, true));
    }

    /** Sets the file format. Only needed if the file name doesn't tell. */
    public Output container(Container container) {
        return with(Flag.FORMAT, container.ffmpegName());
    }

    /** Stops writing after this much. */
    public Output duration(Duration duration) {
        return with(Flag.DURATION, Arguments.positiveSeconds(duration, "The output duration"));
    }

    /**
     * Adds any FFmpeg option for this output. This is the escape hatch for what has no method here.
     *
     * @param name the option with its dash, such as {@code -movflags}
     * @param values its values; none for a switch
     */
    public Output option(String name, String... values) {
        return new Output(
                target, maps, videoEncoder, audioCodec, settings, Arguments.withOption(options, name, values));
    }

    /**
     * The arguments, after checking that the settings fit together.
     *
     * @param inputCount how many inputs the command has
     */
    List<String> arguments(int inputCount) {
        checkTarget();
        checkMaps(inputCount);
        checkVideo();
        checkAudio();

        List<String> arguments = new ArrayList<>();
        maps.forEach(map -> arguments.addAll(List.of(Flag.MAP.text(), map.argument())));
        completeSettings().forEach((flag, value) -> arguments.addAll(List.of(flag.text(), value)));
        arguments.addAll(options);
        arguments.add(target);
        return arguments;
    }

    /** In the order of {@link Flag}, because an {@link EnumMap} keeps that order. */
    private Map<Flag, String> completeSettings() {
        if (videoEncoder == null) {
            return settings;
        }
        Map<Flag, String> complete = videoEncoder.complete(settings);
        if (videoEncoder.codec() == VideoCodec.H265 && VideoTag.isIn(format(), target) && !hasOwnTag()) {
            complete.put(Flag.VIDEO_TAG, VideoTag.H265);
        }
        return complete;
    }

    private boolean hasOwnTag() {
        return options.stream().anyMatch(SETS_VIDEO_TAG.asMatchPredicate());
    }

    /** What {@link #container} or an option says. FFmpeg uses the last format it is given, and options come last. */
    private Optional<String> format() {
        int value = options.lastIndexOf(Flag.FORMAT.text()) + 1;
        return value > 0 && value < options.size() ? Optional.of(options.get(value))
                : Optional.ofNullable(settings.get(Flag.FORMAT));
    }

    private void checkTarget() {
        if (target.equals(Arguments.STANDARD_STREAM) && writesNothing()) {
            return;
        }
        if (Arguments.isStandardStream(target)) {
            throw Arguments.standardStreamRejected(target);
        }
        if (target.startsWith(Arguments.OPTION_PREFIX)) {
            throw new IllegalArgumentException("FFmpeg would read the output \"" + target
                    + "\" as an option. For a file with that name, use Output.of(Path).");
        }
    }

    private boolean writesNothing() {
        return format().filter(Arguments.NULL_FORMAT::equals).isPresent();
    }

    private void checkMaps(int inputCount) {
        maps.stream().filter(map -> map.input() >= inputCount).findFirst().ifPresent(map -> {
            throw new IllegalArgumentException("A map takes streams from input " + map.input()
                    + ", but the last input is " + (inputCount - 1) + ". Inputs are counted from 0.");
        });
        if (!maps.isEmpty() && maps.stream().allMatch(StreamMap::optional)) {
            throw new IllegalArgumentException("An output with mapIfPresent also needs a map that must match."
                    + " Without one, FFmpeg picks streams by itself when nothing is present.");
        }
    }

    /** Empty if no card must be opened for the whole command. */
    Optional<String> device() {
        return Optional.ofNullable(videoEncoder).flatMap(VideoEncoder::device);
    }

    private void checkVideo() {
        if (isCopied(Flag.VIDEO_CODEC)) {
            rejectSettingsOfCopy(VIDEO_ENCODING, "video");
        }
        if (completeSettings().containsKey(Flag.VIDEO_FILTER)) {
            options.stream().filter(SETS_VIDEO_FILTER.asMatchPredicate()).findFirst().ifPresent(option -> {
                throw new IllegalArgumentException(option + " can't be used together with "
                        + (settings.containsKey(Flag.VIDEO_FILTER) ? VIDEO_ENCODING.get(Flag.VIDEO_FILTER)
                                : "the encoder " + videoEncoder + ", which needs a filter itself")
                                + ": FFmpeg would ignore one of them or change their"
                        + " order. Remove one, or add your own filter with videoFilter(VideoFilter.of(...)).");
            });
        }
        if (settings.containsKey(Flag.CRF)) {
            requireCodecFor(Flag.CRF, VideoCodec::supportsCrf);
            checkCrf();
        }
        if (settings.containsKey(Flag.HIGHEST_RATE) && (videoEncoder == null || !videoEncoder.usesGraphicsCard())) {
            if (videoEncoder != null && videoEncoder.codec() == VideoCodec.AV1) {
                throw new IllegalArgumentException("maxVideoKbps works for AV1 only on a graphics card, but this is the"
                        + " processor. Use videoKbps, or choose H264 or H265.");
            }
            requireCodecFor(Flag.HIGHEST_RATE, VideoCodec::keepsHighestRate);
        }
        if (settings.containsKey(Flag.PRESET)) {
            requireCodecFor(Flag.PRESET, VideoCodec::supportsPreset);
        }
    }

    private void requireCodecFor(Flag setting, Predicate<VideoCodec> supported) {
        if (videoEncoder == null || !supported.test(videoEncoder.codec())) {
            throw new IllegalArgumentException(VIDEO_ENCODING.get(setting) + " needs videoCodec to be one of "
                    + VideoCodec.namesWhere(supported) + ", but it is " + describeVideoCodec()
                    + ". For other encoders, use option(...).");
        }
    }

    private String describeVideoCodec() {
        return videoEncoder != null ? videoEncoder.codec().name() : settings.getOrDefault(Flag.VIDEO_CODEC, "not set");
    }

    private void checkCrf() {
        int crf = Integer.parseInt(settings.get(Flag.CRF));
        if (crf < videoEncoder.lowestCrf() || crf > videoEncoder.highestCrf()) {
            throw new IllegalArgumentException("crf for " + videoEncoder.codec()
                    + (videoEncoder.usesGraphicsCard() ? " on the graphics card" : "") + " goes from "
                    + videoEncoder.lowestCrf() + " to " + videoEncoder.highestCrf() + ", but is " + crf + ".");
        }
        if (settings.containsKey(Flag.VIDEO_BITRATE)) {
            throw new IllegalArgumentException("Use crf or videoKbps, not both: one sets the quality, the other the"
                    + " size.");
        }
    }

    private void checkAudio() {
        if (isCopied(Flag.AUDIO_CODEC)) {
            rejectSettingsOfCopy(AUDIO_ENCODING, "audio");
        }
        if (settings.containsKey(Flag.AUDIO_FILTER)) {
            options.stream().filter(SETS_AUDIO_FILTER.asMatchPredicate()).findFirst().ifPresent(option -> {
                throw new IllegalArgumentException(option + " can't be used together with audioFilter: FFmpeg would"
                        + " ignore one of them. Remove one, or add your own filter with"
                        + " audioFilter(AudioFilter.of(...)).");
            });
        }
        if (audioCodec != null && audioCodec.isLossless() && settings.containsKey(Flag.AUDIO_BITRATE)) {
            throw new IllegalArgumentException(audioCodec + " is lossless, so audioKbps has no effect. Remove it.");
        }
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Output output && target.equals(output.target) && maps.equals(output.maps)
                && Objects.equals(videoEncoder, output.videoEncoder) && audioCodec == output.audioCodec
                && settings.equals(output.settings) && options.equals(output.options);
    }

    @Override
    public int hashCode() {
        return Objects.hash(target, maps, videoEncoder, audioCodec, settings, options);
    }

    private boolean isCopied(Flag codec) {
        return COPY.equals(settings.get(codec));
    }

    private void rejectSettingsOfCopy(Map<Flag, String> encodingSettings, String what) {
        Stream.of(Flag.values())
                .filter(flag -> encodingSettings.containsKey(flag) && settings.containsKey(flag))
                .findFirst()
                .ifPresent(flag -> {
                    throw new IllegalArgumentException("The " + what + " is copied, so " + encodingSettings.get(flag)
                            + " can't be applied. Choose a codec, or remove that setting.");
                });
    }

    private Output withVideo(VideoEncoder encoder, String name) {
        return new Output(target, maps, encoder, audioCodec, extended(Flag.VIDEO_CODEC, name), options);
    }

    private Output withAudio(AudioCodec codec, String encoder) {
        return new Output(target, maps, videoEncoder, codec, extended(Flag.AUDIO_CODEC, encoder), options);
    }

    private Output with(Flag flag, String value) {
        return new Output(target, maps, videoEncoder, audioCodec, extended(flag, value), options);
    }

    private Output withMap(StreamMap map) {
        List<StreamMap> extended = new ArrayList<>(maps);
        extended.add(map);
        return new Output(target, List.copyOf(extended), videoEncoder, audioCodec, settings, options);
    }

    private Map<Flag, String> extended(Flag flag, String value) {
        Map<Flag, String> extended = new EnumMap<>(Flag.class);
        extended.putAll(settings);
        extended.put(flag, value);
        return extended;
    }

    private static String kilobits(int value, String what) {
        return Arguments.requireAtLeast(1, value, what) + Arguments.KILOBITS;
    }
}
