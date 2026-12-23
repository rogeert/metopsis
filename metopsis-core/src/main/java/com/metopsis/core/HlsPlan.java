package com.metopsis.core;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What an HLS package will have, worked out for one film.
 *
 * @param pictures the largest first
 */
record HlsPlan(
        Input input,
        Path folder,
        HlsPackage.Settings settings,
        VideoStream film,
        List<HlsPicture> pictures,
        List<HlsTrack<AudioStream>> audio,
        List<HlsTrack<SubtitleStream>> subtitles) {

    /**
     * Where the times of every track start. FFmpeg delays a track with times below zero, each by a different amount, so
     * that picture and sound would no longer match. Pictures and sound never go that far below their
     * start. Subtitles can, if a part of a film is used, so for them FFmpeg may not move anything.
     */
    static final Duration START = Duration.ofSeconds(10);

    private static final Logger LOG = LoggerFactory.getLogger(HlsPlan.class);

    private static final int QUALITY = 23;
    private static final int AUDIO_KBPS = 128;
    private static final int MOST_CHANNELS = 2;

    /** Android promises no more for AAC. */
    private static final int HIGHEST_SAMPLE_RATE = 48_000;

    /**
     * Recordings of a screen or a browser have times in milliseconds and frames when something changes. FFmpeg takes them
     * for 1000 frames per second, and would fill them up to that.
     */
    private static final int MOST_FRAMES = 60;

    /** How much of the highest rate the buffer holds, in seconds. */
    private static final int BUFFER_SECONDS = 2;

    private static final String HLS = "hls";
    private static final String COMPLETE_PLAYLIST = "vod";
    private static final String NONE = "-1";
    private static final String NO_DELAY = "0";
    private static final String NEVER = "0";

    /** Otherwise a graphics card makes key frames at which a segment can't start. */
    private static final String ALWAYS = "1";

    private static final String KEEP_NEGATIVE_TIMES = "disabled";
    private static final String KILOBITS = "k";
    private static final Pattern NUMBER_GIVEN_BY_FFMPEG = Pattern.compile("%\\d*d");

    /** Fills gaps with silence, also the one before sound that starts late. */
    private static final String FILL_WITH_SILENCE = "aresample=async=1:first_pts=0";

    private static final String UNNAMED_AUDIO = "Audio";
    private static final String UNNAMED_SUBTITLES = "Subtitles";

    static HlsPlan of(Input input, MediaInfo info, Path folder, HlsPackage.Settings settings) {
        VideoStream film = filmOf(info);
        HdrFormat.of(film).ifPresent(format -> LOG.warn(
                "The film for {} is in {}. Its colours will look pale, because Metopsis can't convert them yet.",
                folder, format));
        return new HlsPlan(
                input,
                folder,
                settings,
                film,
                HlsPicture.of(film, settings.sizes()),
                HlsTrack.of(info.audioStreams(), UNNAMED_AUDIO, true),
                HlsTrack.of(textSubtitles(info, settings), UNNAMED_SUBTITLES, false));
    }

    /**
     * Refuses what no setting can change.
     *
     * @throws IllegalArgumentException if the film or the folder can't be used
     */
    static void check(MediaInfo info, Path folder) {
        VideoStream film = filmOf(info);
        if (film.width() <= 0 || film.height() <= 0) {
            throw new IllegalArgumentException("ffprobe found no width and height for the video, stream "
                    + film.index() + ". The file may be damaged or incomplete.");
        }
        if (NUMBER_GIVEN_BY_FFMPEG.matcher(folder.toString()).find()) {
            throw new IllegalArgumentException("FFmpeg would put a number in place of the %d in the folder \"" + folder
                    + "\". Choose a path without it.");
        }
    }

    private static VideoStream filmOf(MediaInfo info) {
        return info.videoStreams().stream()
                .filter(Predicate.not(VideoStream::isCoverArt))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "An HLS package needs a video, but the input has none. Cover art doesn't count."));
    }

    private static List<SubtitleStream> textSubtitles(MediaInfo info, HlsPackage.Settings settings) {
        List<SubtitleStream> unsupported =
                info.subtitleStreams().stream().filter(Predicate.not(SubtitleStream::isConvertible)).toList();
        if (!unsupported.isEmpty() && !settings.skipsUnsupportedSubtitles()) {
            String names = unsupported.stream().map(HlsPlan::describe).collect(Collectors.joining(", "));
            throw new IllegalArgumentException("HLS can only have subtitles that can become WebVTT, unlike these: "
                    + names + ". Call withoutUnsupportedSubtitles() to leave them out.");
        }
        return info.subtitleStreams().stream().filter(SubtitleStream::isConvertible).toList();
    }

    /** Such as {@code stream 3 (dvb_teletext, eng)}. */
    private static String describe(SubtitleStream stream) {
        String codec = stream.codecName().orElse("unknown format");
        return "stream " + stream.index() + " ("
                + stream.language().map(language -> codec + ", " + language).orElse(codec) + ")";
    }

    /** The frames per second in the package; empty if unknown. */
    OptionalDouble frameRate() {
        OptionalDouble rate = film.frameRate();
        return rate.isPresent() ? OptionalDouble.of(Math.min(rate.getAsDouble(), MOST_FRAMES)) : rate;
    }

    /** All folders that FFmpeg writes to. */
    List<String> folders() {
        List<String> folders = new ArrayList<>(mediaFolders());
        subtitles.stream().map(HlsLayout::subtitleFolder).forEach(folders::add);
        return List.copyOf(folders);
    }

    /** The folders with segments. */
    List<String> mediaFolders() {
        return Stream.concat(
                        pictures.stream().map(HlsLayout::folderOf), audio.stream().map(HlsLayout::audioFolder))
                .toList();
    }

    /** One run that makes everything, but for the master playlist and the playlists of the subtitles. */
    FFmpegCommand command() {
        List<Output> outputs = new ArrayList<>();
        for (int i = 0; i < pictures.size(); i++) {
            outputs.add(videoOutput(pictures.get(i), label("out", i)));
        }
        audio.forEach(track -> outputs.add(audioOutput(track)));
        subtitles.forEach(track -> outputs.add(subtitleOutput(track)));
        return FFmpegCommand.of(List.of(input), outputs).option(Flag.COMPLEX_FILTER.text(), pictureFilter());
    }

    /** Decodes the film once, and makes all sizes from that. */
    private String pictureFilter() {
        String copies = IntStream.range(0, pictures.size()).mapToObj(i -> label("in", i)).collect(Collectors.joining());
        String split = "[0:" + film.index() + "]split=" + pictures.size() + copies;
        return IntStream.range(0, pictures.size())
                .mapToObj(i -> label("in", i) + "scale=" + pictures.get(i).dimensions().width() + ":"
                        + pictures.get(i).dimensions().height() + ",setsar=1" + label("out", i))
                .collect(Collectors.joining(";", split + ";", ""));
    }

    private static String label(String name, int number) {
        return "[" + name + number + "]";
    }

    private Output videoOutput(HlsPicture picture, String source) {
        int rate = picture.size().maxKbps();
        String length = Arguments.seconds(settings.segmentLength());
        Output output = segments(HlsLayout.folderOf(picture))
                .option(Flag.MAP.text(), source)
                .videoEncoder(settings.encoder())
                .preset(settings.preset())
                .pixelFormat(PixelFormat.YUV420P)
                .crf(QUALITY)
                .option(Flag.HIGHEST_FRAME_RATE.text(), String.valueOf(MOST_FRAMES))
                .option(Flag.HIGHEST_RATE.text(), rate + KILOBITS)
                .option(Flag.RATE_BUFFER.text(), BUFFER_SECONDS * rate + KILOBITS)
                .option(Flag.KEY_FRAMES.text(), "expr:gte(t,n_forced*" + length + ")");
        return settings.encoder().usesGraphicsCard()
                ? output.option(Flag.FULL_KEY_FRAMES.text(), ALWAYS) : output.option(Flag.SCENE_CUTS.text(), NEVER);
    }

    private Output audioOutput(HlsTrack<AudioStream> track) {
        Output output = segments(HlsLayout.audioFolder(track))
                .map(track.stream())
                .audioCodec(AudioCodec.AAC)
                .audioKbps(AUDIO_KBPS)
                .audioChannels(channelsOf(track.stream()))
                .option(Flag.AUDIO_FILTER.text(), FILL_WITH_SILENCE);
        return track.stream().sampleRate() > HIGHEST_SAMPLE_RATE
                ? output.audioSampleRate(HIGHEST_SAMPLE_RATE) : output;
    }

    /** How many channels a track gets. */
    static int channelsOf(AudioStream stream) {
        return stream.channels() == 1 ? 1 : MOST_CHANNELS;
    }

    private Output segments(String name) {
        HlsSegmentFormat format = settings.format();
        Path target = folder.resolve(name);
        Output output = output(target.resolve(HlsLayout.PLAYLIST))
                .option(Flag.FORMAT.text(), HLS)
                .option(Flag.HLS_SEGMENT_LENGTH.text(), Arguments.seconds(settings.segmentLength()))
                .option(Flag.HLS_PLAYLIST_TYPE.text(), COMPLETE_PLAYLIST)
                .option(Flag.HLS_SEGMENT_TYPE.text(), format.ffmpegName())
                .option(Flag.HLS_MASTER_FILE.text(), HlsLayout.CODEC_FILE)
                .option(
                        Flag.HLS_SEGMENT_FILES.text(),
                        Arguments.portableFile(target.resolve(HlsLayout.SEGMENT_NUMBER + format.ending())));
        return switch (format) {
            case FMP4 -> output.option(Flag.HLS_START_FILE.text(), HlsLayout.START_FILE);
            case MPEG_TS -> output.option(Flag.MUX_DELAY.text(), NO_DELAY)
                    .option(Flag.MUX_PRELOAD.text(), NO_DELAY);
        };
    }

    private Output subtitleOutput(HlsTrack<SubtitleStream> track) {
        return output(folder.resolve(HlsLayout.subtitleFolder(track)).resolve(HlsLayout.SUBTITLES))
                .map(track.stream())
                .subtitleCodec(SubtitleCodec.WEBVTT)
                .option(Flag.NEGATIVE_TIMES.text(), KEEP_NEGATIVE_TIMES);
    }

    /** Without the tags of the film: phones store the place of a recording there. */
    private static Output output(Path file) {
        return Output.of(Arguments.portableFile(file))
                .option(Flag.TAGS.text(), NONE)
                .option(Flag.CHAPTERS.text(), NONE)
                .option(Flag.TIME_OFFSET.text(), Arguments.seconds(START));
    }

    /** Films with more colours than ordinary screens show. */
    private enum HdrFormat {
        HDR10("smpte2084"),
        HLG("arib-std-b67");

        private static final String TRANSFER = "color_transfer";

        private final String ffprobeName;

        HdrFormat(String ffprobeName) {
            this.ffprobeName = ffprobeName;
        }

        static Optional<HdrFormat> of(VideoStream film) {
            return Stream.of(values())
                    .filter(format -> format.ffprobeName.equals(film.properties().get(TRANSFER)))
                    .findFirst();
        }
    }
}
