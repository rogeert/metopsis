package com.metopsis.core;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * What an HLS package will have, worked out for one film.
 *
 * @param filmLength how long the whole input is; empty if unknown
 * @param film empty for sound only
 * @param pictures the largest first; none for sound only
 */
record HlsPlan(
        Input input,
        Path folder,
        HlsPackage.Settings settings,
        Optional<Duration> filmLength,
        Optional<VideoStream> film,
        List<HlsPicture> pictures,
        List<HlsTrack<AudioStream>> audio,
        List<HlsTrack<SubtitleStream>> subtitles) {

    /**
     * Where the times of every track start. FFmpeg delays a track with times below zero, each by a different amount, so
     * that picture and sound would no longer match. Pictures and sound never go that far below their
     * start. Subtitles can, if a part of a film is used, so for them FFmpeg may not move anything.
     */
    static final Duration START = Duration.ofSeconds(10);

    private static final PixelFormat PIXELS = PixelFormat.YUV420P;
    private static final int AUDIO_KBPS = 128;
    private static final int SURROUND_KBPS = 384;

    /** Android promises no more for AAC. */
    private static final int HIGHEST_SAMPLE_RATE = 48_000;

    /**
     * Recordings of a screen or a browser have times in milliseconds and frames when something changes. FFmpeg takes
     * them for 1000 frames per second, and would fill them up to that.
     */
    private static final int MOST_FRAMES = 60;

    private static final String HLS = "hls";
    private static final String COMPLETE_PLAYLIST = "vod";
    private static final String NO_DELAY = "0";

    private static final String KEEP_NEGATIVE_TIMES = "disabled";

    /** Otherwise the start time is an empty edit in the start file, which some players ignore. */
    private static final String START_TIME_IN_SEGMENTS = "movflags=+frag_discont";

    private static final Pattern FILLED_IN_BY_FFMPEG = Pattern.compile("%(\\d*d|v)");

    /** Fills gaps with silence, also the one before sound that starts late. */
    private static final String FILL_WITH_SILENCE = "aresample=async=1:first_pts=0";

    private static final String UNNAMED_AUDIO = "Audio";
    private static final String UNNAMED_SUBTITLES = "Subtitles";

    static HlsPlan of(Input input, MediaInfo info, Path folder, HlsPackage.Settings settings) {
        Optional<VideoStream> film = settings.takesNoVideo() ? Optional.empty() : MainStreams.film(info);
        film.ifPresent(HlsPlan::requireSize);
        if (film.isEmpty() && !settings.takesNoVideo()) {
            throw new IllegalArgumentException(
                    "The input has no video. Call withoutVideo() for a package with sound only.");
        }
        TrackNames names = settings.names();
        List<SubtitleStream> convertible = names.ofSubtitles(
                info.subtitleStreams().stream().filter(SubtitleStream::isConvertible).toList());
        HlsPlan plan = new HlsPlan(
                input,
                folder,
                settings,
                info.duration(),
                film,
                film.map(video -> settings.copiesVideo() ? List.of(HlsPicture.copied(video))
                        : HlsPicture.of(video, settings.sizes())).orElse(List.of()),
                audioTracks(info, settings),
                HlsTrack.of(
                        names.ofSubtitles(subtitlesFor(info, settings)),
                        settings.subtitleFolders().foldersOf(convertible),
                        UNNAMED_SUBTITLES, Optional.empty()));
        if (settings.addsToExisting() && plan.audio().isEmpty() && plan.subtitles().isEmpty()) {
            throw new IllegalArgumentException("Nothing is left to add: neither sound nor subtitles were chosen, or the"
                    + " input has none.");
        }
        if (!settings.addsToExisting() && plan.mediaFolders().isEmpty()) {
            throw new IllegalArgumentException("Nothing is left to play: the package would have neither video nor"
                    + " sound. Keep at least one.");
        }
        film.ifPresent(video -> plan.checkVideo());
        HlsFolderPattern.checkTogether(
                Stream.concat(plan.mediaFolders().stream(), plan.subtitleFolders().stream()).toList());
        return plan;
    }

    private static List<HlsTrack<AudioStream>> audioTracks(MediaInfo info, HlsPackage.Settings settings) {
        List<AudioStream> film = settings.names().ofAudio(info.audioStreams());
        Optional<List<AudioStream>> wanted = settings.audio().map(settings.names()::ofAudio);
        return HlsTrack.of(
                wanted.orElse(film), settings.audioFolders().foldersOf(film), UNNAMED_AUDIO,
                wanted.map(chosen -> chosen.stream().findFirst())
                        .orElseGet(() -> HlsTrack.markedOrFirst(film)));
    }

    /**
     * Refuses what no setting can change.
     *
     * @throws IllegalArgumentException if the film or the folder can't be used
     */
    static void check(MediaInfo info, Path folder) {
        if (MainStreams.film(info).isEmpty() && info.audioStreams().isEmpty() && info.subtitleStreams().isEmpty()) {
            throw new IllegalArgumentException("An HLS package needs video or sound, or subtitles for one that is"
                    + " there, but the input has nothing of that. Cover art doesn't count.");
        }
        if (FILLED_IN_BY_FFMPEG.matcher(folder.toString()).find()) {
            throw new IllegalArgumentException("FFmpeg would put something else in place of the %d or %v in the folder"
                    + " \"" + folder + "\". Choose a path without it.");
        }
    }

    private static void requireSize(VideoStream film) {
        try {
            ShownSize.of(film);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    e.getMessage() + " Call withoutVideo() for a package with sound only.", e);
        }
    }

    private static List<SubtitleStream> subtitlesFor(MediaInfo info, HlsPackage.Settings settings) {
        List<SubtitleStream> chosen = settings.subtitles().orElse(info.subtitleStreams());
        List<SubtitleStream> unsupported =
                chosen.stream().filter(Predicate.not(SubtitleStream::isConvertible)).toList();
        if (!unsupported.isEmpty() && !settings.skipsUnsupportedSubtitles()) {
            String names = unsupported.stream().map(HlsPlan::describe).collect(Collectors.joining(", "));
            throw new IllegalArgumentException("HLS can only have subtitles that can become WebVTT, unlike these: "
                    + names + ". Call withoutUnsupportedSubtitles() to leave them out, or choose others with"
                    + " subtitleTracks(...).");
        }
        return chosen.stream().filter(SubtitleStream::isConvertible).toList();
    }

    /** Such as {@code stream 3 (dvb_teletext, eng)}. */
    private static String describe(SubtitleStream stream) {
        String codec = stream.codecName().orElse("unknown format");
        return "stream " + stream.index() + " ("
                + stream.language().map(language -> codec + ", " + language).orElse(codec) + ")";
    }

    private HlsVideoFormat videoFormat() {
        return settings.copiesVideo()
                ? film.flatMap(HlsCopying::formatOf).orElseThrow() : HlsVideoFormat.of(settings.encoder().codec());
    }

    private void checkVideo() {
        HlsVideoFormat video = videoFormat();
        if (video.needsFmp4() && settings.format() != HlsSegmentFormat.FMP4) {
            throw new IllegalArgumentException(video + " can't be in " + settings.format()
                    + " segments, because players don't take it there. Use segmentFormat(FMP4), or H264.");
        }
        if (settings.copiesVideo() && input.start().isPresent()) {
            throw new IllegalArgumentException("A picture that is copied can only start at a key frame, so it wouldn't"
                    + " fit the sound. Cut the film with Recipes.trimFast first, or leave out copyVideo().");
        }
    }

    /** The frames per second in the package; empty if unknown. */
    OptionalDouble frameRate() {
        OptionalDouble rate = film.map(VideoStream::frameRate).orElse(OptionalDouble.empty());
        return rate.isPresent() && !settings.copiesVideo()
                ? OptionalDouble.of(Math.min(rate.getAsDouble(), MOST_FRAMES)) : rate;
    }

    /**
     * How many pictures FFmpeg writes per second. It repeats some if the film has fewer in places. Empty if unknown, or
     * without a picture.
     */
    OptionalDouble writtenFrameRate() {
        if (pictures.isEmpty()) {
            return OptionalDouble.empty();
        }
        if (settings.copiesVideo() || frameRate().isEmpty()) {
            return frameRate();
        }
        double claimed = film.map(SteadyPicture::claimedRate).orElse(0.0);
        return OptionalDouble.of(Math.min(MOST_FRAMES, Math.max(claimed, frameRate().getAsDouble())));
    }

    /** How long the package will be; empty if unknown. */
    Optional<Duration> length() {
        return input.lengthOf(filmLength);
    }

    /** Where a picture size goes, relative to the package. */
    String folderOf(HlsPicture picture) {
        return settings.videoFolders().folderOf(picture.size());
    }

    /** What the package will have in which folder. */
    HlsRecord record() {
        Map<String, HlsLayout.Content> folders = new LinkedHashMap<>();
        mediaFolders().forEach(name -> folders.put(name, HlsLayout.Content.MEDIA));
        subtitleFolders().forEach(name -> folders.put(name, HlsLayout.Content.SUBTITLES));
        return new HlsRecord(folders);
    }

    private List<String> subtitleFolders() {
        return subtitles.stream().map(HlsTrack::folder).toList();
    }

    /** The folders with segments. */
    List<String> mediaFolders() {
        return Stream.concat(pictures.stream().map(this::folderOf), audio.stream().map(HlsTrack::folder)).toList();
    }

    /** One run that makes everything, but for the master playlist and the playlists of the subtitles. */
    FFmpegCommand command() {
        List<Output> outputs = new ArrayList<>();
        for (int i = 0; i < pictures.size(); i++) {
            outputs.add(videoOutput(pictures.get(i), label("out", i)));
        }
        audio.forEach(track -> outputs.add(audioOutput(track)));
        subtitles.forEach(track -> outputs.add(subtitleOutput(track)));
        FFmpegCommand command = FFmpegCommand.of(List.of(input), outputs);
        return film.filter(video -> !settings.copiesVideo())
                .map(video -> command.option(Flag.COMPLEX_FILTER.text(), pictureFilter(video))).orElse(command);
    }

    /** Decodes the film once, and makes all sizes from that. */
    private String pictureFilter(VideoStream film) {
        String copies = IntStream.range(0, pictures.size()).mapToObj(i -> label("in", i)).collect(Collectors.joining());
        String start = "[0:" + film.index() + "]";
        String toSdr = HdrFormat.toSdr(film);
        // In the largest size, because the conversion is slow.
        String colours = toSdr.isEmpty() ? "" : scale(pictures.getFirst()) + toSdr + ",";
        String upload = settings.encoder().uploadInGraph(PIXELS);
        String split = start + colours + "split=" + pictures.size() + copies;
        return IntStream.range(0, pictures.size())
                .mapToObj(i -> label("in", i) + scale(pictures.get(i)) + upload + label("out", i))
                .collect(Collectors.joining(";", split + ";", ""));
    }

    private static String scale(HlsPicture picture) {
        return "scale=" + picture.dimensions().width() + ":" + picture.dimensions().height() + ",setsar=1";
    }

    private static String label(String name, int number) {
        return "[" + name + number + "]";
    }

    private Output videoOutput(HlsPicture picture, String source) {
        if (settings.copiesVideo()) {
            return videoFormat().copy(segments(folderOf(picture)).map(film.orElseThrow()));
        }
        String length = Arguments.seconds(settings.segmentLength());
        Output mapped = segments(folderOf(picture)).option(Flag.MAP.text(), source).pixelFormat(PIXELS);
        Output output = videoFormat()
                .encode(mapped, settings.encoder().afterGraph(), settings.preset(), picture.size())
                .option(Flag.HIGHEST_FRAME_RATE.text(), String.valueOf(MOST_FRAMES))
                .option(Flag.KEY_FRAMES.text(), "expr:gte(t,n_forced*" + length + ")");
        for (Map.Entry<Flag, String> setting : settings.encoder().forSegments().entrySet()) {
            output = output.option(setting.getKey().text(), setting.getValue());
        }
        return output;
    }

    private Output audioOutput(HlsTrack<AudioStream> track) {
        HlsAudioChannels layout = layoutOf(track.stream());
        Output output = segments(track.folder())
                .map(track.stream())
                .audioCodec(AudioCodec.AAC)
                .audioKbps(kbpsFor(layout))
                .audioChannels(layout.channels())
                .option(Flag.AUDIO_FILTER.text(), FILL_WITH_SILENCE);
        OptionalInt sampleRate = track.stream().sampleRate() > HIGHEST_SAMPLE_RATE
                ? OptionalInt.of(HIGHEST_SAMPLE_RATE)
                : AacSettings.sampleRateFor(layout.channels(), track.stream().sampleRate());
        return sampleRate.isPresent() ? output.audioSampleRate(sampleRate.getAsInt()) : output;
    }

    private int kbpsFor(HlsAudioChannels layout) {
        int kbps = settings.audioKbps().orElse(layout == HlsAudioChannels.SURROUND_5_1 ? SURROUND_KBPS : AUDIO_KBPS);
        return layout == HlsAudioChannels.MONO ? Math.min(kbps, AacSettings.HIGHEST_SAFE_MONO) : kbps;
    }

    /** The channels that a track gets. */
    HlsAudioChannels layoutOf(AudioStream track) {
        return settings.maxAudioChannels().fitting(track);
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
            case FMP4 -> output.option(Flag.HLS_START_FILE.text(), HlsLayout.START_FILE)
                    .option(Flag.HLS_SEGMENT_OPTIONS.text(), START_TIME_IN_SEGMENTS);
            case MPEG_TS -> output.option(Flag.MUX_DELAY.text(), NO_DELAY)
                    .option(Flag.MUX_PRELOAD.text(), NO_DELAY);
        };
    }

    private Output subtitleOutput(HlsTrack<SubtitleStream> track) {
        return output(folder.resolve(track.folder()).resolve(HlsLayout.SUBTITLES))
                .map(track.stream())
                .subtitleCodec(SubtitleCodec.WEBVTT)
                .option(Flag.NEGATIVE_TIMES.text(), KEEP_NEGATIVE_TIMES);
    }

    /** Without the tags of the film: phones store the place of a recording there. */
    private static Output output(Path file) {
        return Output.of(Arguments.portableFile(file))
                .option(Flag.TAGS.text(), Arguments.FROM_NO_INPUT)
                .option(Flag.CHAPTERS.text(), Arguments.FROM_NO_INPUT)
                .option(Flag.TIME_OFFSET.text(), Arguments.seconds(START));
    }
}
