package com.metopsis.core;

import com.metopsis.core.HlsFolderPattern.Kind;
import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Consumer;

/**
 * A folder with a film for HLS players, such as those in browsers and phones: the film in several picture sizes, cut
 * into short segments, with its audio tracks, its text subtitles and the playlists that list them.
 *
 * <pre>{@code
 * MediaInfo film = ffmpeg.probe(Path.of("holiday.mkv"));
 * HlsPackage hls = HlsPackage.of(film, Path.of("holiday-stream"));
 * ffmpeg.run(hls);
 * }</pre>
 *
 * <p>By default, everything in the film is taken. {@link #audioTracks}, {@link #subtitleTracks} and {@link
 * #withoutVideo} choose. The folders are <code>video/{quality}</code>, <code>audio/{language}</code> and
 * <code>subtitles/{language}</code>, unless {@link #videoFolders}, {@link #audioFolders} or {@link #subtitleFolders}
 * say otherwise.
 *
 * <p>Run it like a command: with {@link FFmpeg#run(FFmpegTask)} or {@link FFmpeg#start(FFmpegTask)}. A run that is
 * stopped early leaves a shorter package that can be played. If there is a {@link #masterPlaylist()}, the package is
 * usable.
 *
 * <p>The video becomes H.264 with 8 bits, unless {@link #videoCodec} or {@link #copyVideo} say otherwise, and the
 * colours of an HDR film are converted for ordinary screens. The sound becomes AAC, in stereo or mono unless {@link
 * #maxAudioChannels} allows more. Titles, places and other tags of the film stay out of the files.
 *
 * <p>Packages are immutable: every method returns a new one.
 */
public final class HlsPackage implements FFmpegTask {

    private static final Set<HlsSize> DEFAULT_SIZES = EnumSet.range(HlsSize.P1080, HlsSize.P360);
    private static final Duration DEFAULT_LENGTH = Duration.ofSeconds(6);
    private static final Duration SHORTEST = Duration.ofSeconds(1);
    private static final Duration LONGEST = Duration.ofSeconds(60);
    private static final int LOWEST_AUDIO_KBPS = 32;
    private static final int HIGHEST_AUDIO_KBPS = 640;

    private final Input input;
    private final MediaInfo info;
    private final Path folder;
    private final Settings settings;

    /**
     * What can be chosen.
     *
     * @param audio empty for all tracks
     * @param subtitles empty for all tracks
     * @param audioKbps empty for the usual rate of the channels
     * @param key empty for a package that isn't encrypted
     */
    record Settings(
            Set<HlsSize> sizes,
            Duration segmentLength,
            HlsSegmentFormat format,
            Preset preset,
            VideoEncoder encoder,
            boolean copiesVideo,
            boolean leavesOutVideo,
            Optional<List<AudioStream>> audio,
            Optional<List<SubtitleStream>> subtitles,
            OptionalInt audioKbps,
            HlsAudioChannels maxAudioChannels,
            HlsFolderPattern videoFolders,
            HlsFolderPattern audioFolders,
            HlsFolderPattern subtitleFolders,
            TrackNames names,
            Optional<HlsKey> key,
            boolean skipsUnsupportedSubtitles,
            Existing existing,
            boolean deletesOnFailure) {

        boolean overwrites() {
            return existing == Existing.DELETE;
        }

        boolean addsToExisting() {
            return existing == Existing.ADD || existing == Existing.ADD_OR_REPLACE;
        }

        boolean takesNoVideo() {
            return leavesOutVideo || addsToExisting();
        }
    }

    /** What to do with a package that is already in the folder. */
    enum Existing {
        KEEP,
        DELETE,
        ADD,
        ADD_OR_REPLACE
    }

    /** Changes single settings by name, so that no method has to repeat the others. */
    private static final class SettingsBuilder {

        private Set<HlsSize> sizes = DEFAULT_SIZES;
        private Duration segmentLength = DEFAULT_LENGTH;
        private HlsSegmentFormat format = HlsSegmentFormat.FMP4;
        private Preset preset = Preset.MEDIUM;
        private VideoEncoder encoder = VideoEncoder.onProcessor(VideoCodec.H264);
        private boolean copiesVideo;
        private boolean leavesOutVideo;
        private Optional<List<AudioStream>> audio = Optional.empty();
        private Optional<List<SubtitleStream>> subtitles = Optional.empty();
        private OptionalInt audioKbps = OptionalInt.empty();
        private HlsAudioChannels maxAudioChannels = HlsAudioChannels.STEREO;
        private HlsFolderPattern videoFolders = HlsFolderPattern.of(Kind.VIDEO, "video/" + HlsFolderPart.QUALITY);
        private HlsFolderPattern audioFolders = HlsFolderPattern.of(Kind.AUDIO, "audio/" + HlsFolderPart.LANGUAGE);
        private HlsFolderPattern subtitleFolders =
                HlsFolderPattern.of(Kind.SUBTITLES, "subtitles/" + HlsFolderPart.LANGUAGE);
        private TrackNames names = TrackNames.NONE;
        private Optional<HlsKey> key = Optional.empty();
        private boolean skipsUnsupportedSubtitles;
        private Existing existing = Existing.KEEP;
        private boolean deletesOnFailure;

        /** Starts with the defaults. */
        SettingsBuilder() {}

        SettingsBuilder(Settings settings) {
            sizes = settings.sizes;
            segmentLength = settings.segmentLength;
            format = settings.format;
            preset = settings.preset;
            encoder = settings.encoder;
            copiesVideo = settings.copiesVideo;
            leavesOutVideo = settings.leavesOutVideo;
            audio = settings.audio;
            subtitles = settings.subtitles;
            audioKbps = settings.audioKbps;
            maxAudioChannels = settings.maxAudioChannels;
            videoFolders = settings.videoFolders;
            audioFolders = settings.audioFolders;
            subtitleFolders = settings.subtitleFolders;
            names = settings.names;
            key = settings.key;
            skipsUnsupportedSubtitles = settings.skipsUnsupportedSubtitles;
            existing = settings.existing;
            deletesOnFailure = settings.deletesOnFailure;
        }

        Settings build() {
            return new Settings(sizes, segmentLength, format, preset, encoder, copiesVideo, leavesOutVideo, audio,
                    subtitles, audioKbps, maxAudioChannels, videoFolders, audioFolders, subtitleFolders, names, key,
                    skipsUnsupportedSubtitles, existing, deletesOnFailure);
        }
    }

    private HlsPackage(Input input, MediaInfo info, Path folder, Settings settings) {
        this.input = Objects.requireNonNull(input, "input");
        this.info = Objects.requireNonNull(info, "info");
        this.folder = Objects.requireNonNull(folder, "folder");
        this.settings = settings;
    }

    /**
     * A package made from what was probed.
     *
     * @param film what {@link FFmpeg#probe(Path)} or {@link FFmpeg#probe(String)} says
     * @param folder where to make it. It may be missing, but not the folder around it
     * @throws IllegalArgumentException if there is neither video nor sound nor subtitles, or if FFmpeg would change the
     *     name of the folder
     */
    public static HlsPackage of(MediaInfo film, Path folder) {
        return of(film.input(), film, folder);
    }

    /**
     * A package made from an address, or from a part of a film.
     *
     * @param info what {@link FFmpeg#probe(String)} says about the same input
     * @param folder where to make it. It may be missing, but not the folder around it
     * @throws IllegalArgumentException if there is neither video nor sound nor subtitles, or if FFmpeg would change the
     *     name of the folder
     */
    public static HlsPackage of(Input input, MediaInfo info, Path folder) {
        HlsPlan.check(info, folder);
        return new HlsPackage(input, info, folder, new SettingsBuilder().build());
    }

    /**
     * Sets the picture sizes. Without this, they are {@link HlsSize#P1080}, {@link HlsSize#P720}, {@link HlsSize#P480}
     * and {@link HlsSize#P360}. The picture is never made larger: a size larger than the film gives the film's own
     * size.
     */
    public HlsPackage sizes(HlsSize size, HlsSize... more) {
        Set<HlsSize> chosen = EnumSet.of(size, more);
        return with(changed -> changed.sizes = chosen);
    }

    /** Sets how long the segments are, from 1 to 60 seconds. Without this, it is 6 seconds. */
    public HlsPackage segmentLength(Duration length) {
        if (length.compareTo(SHORTEST) < 0 || length.compareTo(LONGEST) > 0) {
            throw new IllegalArgumentException(
                    "The segments must be 1 to 60 seconds long, but the length is " + length + ".");
        }
        return with(changed -> changed.segmentLength = length);
    }

    /**
     * Sets the file format of the segments. Without this, it is {@link HlsSegmentFormat#FMP4}, the only one for H.265
     * and AV1.
     */
    public HlsPackage segmentFormat(HlsSegmentFormat format) {
        Objects.requireNonNull(format, "format");
        return with(changed -> changed.format = format);
    }

    /** Trades encoding time against size. Without this, it is {@link Preset#MEDIUM}. */
    public HlsPackage preset(Preset preset) {
        Objects.requireNonNull(preset, "preset");
        return with(changed -> changed.preset = preset);
    }

    /**
     * Encodes all sizes with this codec, on the processor. Without this, it is {@link VideoCodec#H264}, which plays
     * everywhere. {@link VideoCodec#H265} and {@link VideoCodec#AV1} need less space for the same picture, but older
     * devices and some browsers can't play them. AV1 takes many times longer, and ignores the {@link #preset}.
     *
     * @throws IllegalArgumentException for any other codec
     */
    public HlsPackage videoCodec(VideoCodec codec) {
        return videoEncoder(VideoEncoder.onProcessor(codec));
    }

    /**
     * Encodes all sizes on the graphics card or the processor, as {@link FFmpeg#graphicsCardOrProcessor(VideoCodec)} or
     * {@link FFmpeg#graphicsCard(VideoCodec)} found out for a codec that {@link #videoCodec} takes. Without this, it is
     * the processor.
     *
     * <p>Every size is one encode on the card, and its driver limits how many run at once, to 12 or fewer. If the card
     * refuses a size, for example because it is very small, the run fails.
     *
     * @throws IllegalArgumentException if the encoder is for another codec
     */
    public HlsPackage videoEncoder(VideoEncoder encoder) {
        HlsVideoFormat.of(encoder.codec());
        return with(changed -> changed.encoder = encoder);
    }

    /**
     * Copies the picture of the film instead of encoding it: very fast, and without loss. The package then has one
     * size, that of the film, so {@link #sizes}, {@link #preset} and the encoder have no effect. The sound is still
     * encoded.
     *
     * <p>A segment can only start at a key frame of the film. If those are far apart, segments get longer than {@link
     * #segmentLength}, and players start and jump more slowly.
     *
     * <p>To encode only films that can't be copied, catch the exception. An input that starts later than the film is
     * refused when the package is run.
     *
     * @throws IllegalArgumentException if the film can't be copied, with the reason: only H.264, H.265 and AV1 with 8
     *     bits can, and nothing that is in HDR, interlaced or has to be turned
     */
    public HlsPackage copyVideo() {
        HlsCopying.check(MainStreams.film(info).orElseThrow(
                () -> new IllegalArgumentException("The input has no video that could be copied.")));
        return with(changed -> changed.copiesVideo = true);
    }

    /**
     * Leaves out the video, for a package with sound only. A file without a picture needs this too. What was set for
     * the video then has no effect.
     */
    public HlsPackage withoutVideo() {
        return with(changed -> changed.leavesOutVideo = true);
    }

    /**
     * Chooses the audio tracks, in the order in which players list them. The first is the default. An empty list means
     * no sound. Without this, all are taken, and the default is the one that the film marks, or else the first.
     *
     * @param tracks from {@link MediaInfo#audioStreams()} of what this package was made with
     * @throws IllegalArgumentException if a track isn't from this film, or is there twice
     */
    public HlsPackage audioTracks(List<AudioStream> tracks) {
        List<AudioStream> chosen = fromFilm(tracks, info.audioStreams(), "an audio track", "audioStreams()");
        return with(changed -> changed.audio = Optional.of(chosen));
    }

    /**
     * Sets the bit rate of every audio track, from 32 to 640 kbit/s. Without this, a track gets 128, or 384 if it has
     * {@link HlsAudioChannels#SURROUND_5_1}. A mono track never gets more than 128, because FFmpeg 9.1 can hang at some
     * higher rates, and no track gets more than AAC allows: 576 for stereo at 48 kHz.
     */
    public HlsPackage audioKbps(int kilobitsPerSecond) {
        if (kilobitsPerSecond < LOWEST_AUDIO_KBPS || kilobitsPerSecond > HIGHEST_AUDIO_KBPS) {
            throw new IllegalArgumentException("The audio bit rate must be " + LOWEST_AUDIO_KBPS + " to "
                    + HIGHEST_AUDIO_KBPS + " kbit/s, but is " + kilobitsPerSecond + ".");
        }
        return with(changed -> changed.audioKbps = OptionalInt.of(kilobitsPerSecond));
    }

    /**
     * Mixes tracks with more channels down to this. Mono stays mono, and stereo stays stereo. If 5.1 is allowed, tracks
     * with 3 to 5 channels become 5.1, with silence in the missing ones. Without this, it is {@link
     * HlsAudioChannels#STEREO}, which every player can play.
     */
    public HlsPackage maxAudioChannels(HlsAudioChannels most) {
        Objects.requireNonNull(most, "most");
        return with(changed -> changed.maxAudioChannels = most);
    }

    /**
     * Chooses the subtitle tracks, in the order in which players list them. An empty list means none. Players show no
     * subtitles until the viewer picks some, except forced ones. Without this, all are taken.
     *
     * @param tracks from {@link MediaInfo#subtitleStreams()} of what this package was made with
     * @throws IllegalArgumentException if a track isn't from this film, or is there twice
     */
    public HlsPackage subtitleTracks(List<SubtitleStream> tracks) {
        List<SubtitleStream> chosen =
                fromFilm(tracks, info.subtitleStreams(), "a subtitle track", "subtitleStreams()");
        return with(changed -> changed.subtitles = Optional.of(chosen));
    }

    /**
     * Sets the language of an audio track, whatever the film says. The language names the folder, and players show it
     * unless the track has a title.
     *
     * @param track from {@link MediaInfo#audioStreams()} of what this package was made with
     * @param language a code such as {@code it}, {@code ita} or {@code pt-BR}
     * @throws IllegalArgumentException if the track isn't from this film, or if this is no language code
     */
    public HlsPackage language(AudioStream track, String language) {
        return withLanguage(fromFilm(track), language);
    }

    /**
     * Sets the language of a subtitle track, as {@link #language(AudioStream, String)} does for sound. An {@code .srt}
     * file never states it.
     *
     * @param track from {@link MediaInfo#subtitleStreams()} of what this package was made with
     * @throws IllegalArgumentException if the track isn't from this film, or if this is no language code
     */
    public HlsPackage language(SubtitleStream track, String language) {
        return withLanguage(fromFilm(track), language);
    }

    /**
     * Sets what players call an audio track, such as {@code Commentary}. Without this, it is the title in the film, or
     * else the language.
     *
     * @param track from {@link MediaInfo#audioStreams()} of what this package was made with
     * @throws IllegalArgumentException if the track isn't from this film, or if the title is empty
     */
    public HlsPackage title(AudioStream track, String title) {
        return withTitle(fromFilm(track), title);
    }

    /**
     * Sets what players call a subtitle track, as {@link #title(AudioStream, String)} does for sound.
     *
     * @param track from {@link MediaInfo#subtitleStreams()} of what this package was made with
     * @throws IllegalArgumentException if the track isn't from this film, or if the title is empty
     */
    public HlsPackage title(SubtitleStream track, String title) {
        return withTitle(fromFilm(track), title);
    }

    private HlsPackage withLanguage(MediaStream track, String language) {
        if (LanguageCode.of(language).isEmpty()) {
            throw new IllegalArgumentException("\"" + language + "\" is no language code. Use one such as \"it\" or"
                    + " \"pt-BR\".");
        }
        return with(changed -> changed.names = changed.names.withLanguage(track, language));
    }

    private HlsPackage withTitle(MediaStream track, String title) {
        Arguments.requireText(title, "The title");
        return with(changed -> changed.names = changed.names.withTitle(track, title));
    }

    private AudioStream fromFilm(AudioStream track) {
        return fromFilm(List.of(track), info.audioStreams(), "an audio track", "audioStreams()").getFirst();
    }

    private SubtitleStream fromFilm(SubtitleStream track) {
        return fromFilm(List.of(track), info.subtitleStreams(), "a subtitle track", "subtitleStreams()").getFirst();
    }

    private static <S extends MediaStream> List<S> fromFilm(List<S> tracks, List<S> film, String kind, String method) {
        Set<S> chosen = new HashSet<>();
        for (S track : tracks) {
            if (!film.contains(track)) {
                throw new IllegalArgumentException("Stream " + track.index() + " isn't " + kind
                        + " of this film. Choose from"
                        + " " + method + " of the MediaInfo that the package was made with.");
            }
            if (!chosen.add(track)) {
                throw new IllegalArgumentException("Stream " + track.index() + " is chosen twice."
                        + " Name each track once.");
            }
        }
        return List.copyOf(tracks);
    }

    /**
     * Sets the folder of each picture size, inside the folder of the package. Without this, it is
     * <code>video/{quality}</code>.
     *
     * @param pattern folders separated by {@code /}, with {@link HlsFolderPart#QUALITY} in it. Names can have the
     *     letters a to z, digits, {@code -} and {@code .}, and all have up to 100 characters together
     * @throws IllegalArgumentException if the pattern can't be used; the message says why
     */
    public HlsPackage videoFolders(String pattern) {
        HlsFolderPattern folders = HlsFolderPattern.of(Kind.VIDEO, pattern);
        return with(changed -> changed.videoFolders = folders);
    }

    /**
     * Sets the folder of each audio track. Without this, it is <code>audio/{language}</code>. If two tracks of the film
     * would get the same folder, the later one gets {@code -2} behind it. That doesn't depend on which are chosen, so a
     * track always has the same address.
     *
     * @param pattern as for {@link #videoFolders}, but with {@link HlsFolderPart#LANGUAGE} and {@link
     *     HlsFolderPart#NUMBER}, both optional
     * @throws IllegalArgumentException if the pattern can't be used; the message says why
     */
    public HlsPackage audioFolders(String pattern) {
        HlsFolderPattern folders = HlsFolderPattern.of(Kind.AUDIO, pattern);
        return with(changed -> changed.audioFolders = folders);
    }

    /**
     * Sets the folder of each subtitle track, as {@link #audioFolders} does for sound. Without this, it is
     * <code>subtitles/{language}</code>.
     *
     * @throws IllegalArgumentException if the pattern can't be used; the message says why
     */
    public HlsPackage subtitleFolders(String pattern) {
        HlsFolderPattern folders = HlsFolderPattern.of(Kind.SUBTITLES, pattern);
        return with(changed -> changed.subtitleFolders = folders);
    }

    /**
     * Leaves out subtitles that can't become WebVTT, the only format that HLS has: those made of pictures, as on DVDs
     * and Blu-ray discs, and formats that FFmpeg can't read. Without this, a run is refused if any of them was chosen,
     * or if none were chosen and the film has any. {@link SubtitleStream#isConvertible()} tells which they are.
     */
    public HlsPackage withoutUnsupportedSubtitles() {
        return with(changed -> changed.skipsUnsupportedSubtitles = true);
    }

    /**
     * Encrypts video and sound with AES-128, so that only players that get the key can play them. Subtitles stay
     * readable. This is no copy protection as in shops for films (DRM). For Safari, {@link HlsSegmentFormat#MPEG_TS} is
     * the safer {@link #segmentFormat}; nobody has tested encrypted packages there yet.
     *
     * <p>FFmpeg writes the segments unencrypted. When it is done, they are encrypted, which takes about as long as
     * copying the package. So publish the folder only when the run has ended. With {@link #addToExisting()}, the new
     * sound is in the folder {@code metopsis.added} until then: a web server must not give that to anyone. If the run
     * fails or is stopped too early, everything unencrypted is deleted. Only if this program is killed can it stay.
     */
    public HlsPackage encryptedWith(HlsKey key) {
        Objects.requireNonNull(key, "key");
        return with(changed -> changed.key = Optional.of(key));
    }

    /**
     * Adds the audio and subtitle tracks to the package that is already in the folder, instead of making a new one. The
     * video of the input isn't used.
     *
     * <pre>{@code
     * MediaInfo italian = ffmpeg.probe(Path.of("italian.srt"));
     * ffmpeg.run(HlsPackage.of(italian, Path.of("holiday-stream"))
     *         .addToExisting()
     *         .language(italian.subtitleStreams().getFirst(), "it"));
     * }</pre>
     *
     * <p>The new tracks must have the same times as the film. The package can be played while this runs, and changes
     * only when everything is complete; after a failure or a stop, it is as before. If it has a track in the same
     * folder, the run is refused; see {@link #addToExistingOrReplace()}. The default track stays the same. Only
     * packages of Metopsis can be changed.
     *
     * <p>{@link #segmentFormat} must be the one of the package, and {@link #segmentLength} should be. New sound for an
     * encrypted package needs {@link #encryptedWith} too. The settings for the picture have no effect. The last call of
     * this, {@link #addToExistingOrReplace()} and {@link #overwrite()} counts.
     */
    public HlsPackage addToExisting() {
        return with(changed -> changed.existing = Existing.ADD);
    }

    /**
     * As {@link #addToExisting()}, but tracks of the package that are in the same folders are replaced. One that was
     * the default stays it.
     */
    public HlsPackage addToExistingOrReplace() {
        return with(changed -> changed.existing = Existing.ADD_OR_REPLACE);
    }

    /**
     * Deletes an earlier package in the folder at the start of the run. It is gone even if the run then fails. If the
     * folder has anything else in it, the run fails and nothing is deleted. The comments at the end of the master
     * playlist tell which folders belong to the package, so they have to stay.
     */
    public HlsPackage overwrite() {
        return with(changed -> changed.existing = Existing.DELETE);
    }

    @Override
    public HlsPackage deleteOutputOnFailure() {
        return with(changed -> changed.deletesOnFailure = true);
    }

    @Override
    public List<String> arguments() {
        return plan().command().arguments();
    }

    /** The file whose address players need. It is written last. */
    public Path masterPlaylist() {
        return folder.resolve(HlsLayout.MASTER);
    }

    private HlsPackage with(Consumer<SettingsBuilder> change) {
        SettingsBuilder changed = new SettingsBuilder(settings);
        change.accept(changed);
        return new HlsPackage(input, info, folder, changed.build());
    }

    /**
     * Works out what to make.
     *
     * @throws IllegalArgumentException if the settings don't fit the film or each other
     */
    HlsPlan plan() {
        return HlsPlan.of(input, info, settings.addsToExisting() ? folder.resolve(HlsLayout.ADDED) : folder, settings);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof HlsPackage hls && input.equals(hls.input) && info.equals(hls.info)
                && folder.equals(hls.folder) && settings.equals(hls.settings);
    }

    @Override
    public int hashCode() {
        return Objects.hash(input, info, folder, settings);
    }

    /** Where it is made, for reading only. */
    @Override
    public String toString() {
        return "HLS package " + folder;
    }
}
