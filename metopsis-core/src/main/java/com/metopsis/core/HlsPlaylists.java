package com.metopsis.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Writes the playlists that FFmpeg doesn't: those of the subtitles, and the master playlist at the very end. */
final class HlsPlaylists {

    private static final Logger LOG = LoggerFactory.getLogger(HlsPlaylists.class);

    /** Players start with the first size, so that one should fit a usual connection. */
    private static final HlsSize FIRST = HlsSize.P720;

    /** How a master playlist calls the types of tracks. */
    static final String AUDIO = "AUDIO";
    static final String SUBTITLES = "SUBTITLES";

    private static final String AUDIO_GROUP = "audio";
    private static final String SUBTITLE_GROUP = "subtitles";
    private static final String LINE_BREAK = "\n";

    /** How many times longer than asked for a segment may be without a warning. */
    private static final int MUCH_LONGER = 3;

    private final HlsPlan plan;

    HlsPlaylists(HlsPlan plan) {
        this.plan = plan;
    }

    /**
     * Completes the package after FFmpeg has ended properly.
     *
     * @param mayBeMissing whether FFmpeg was stopped, perhaps before it wrote anything. Then there is nothing to do
     * @param isAbandoned whether to give up
     * @throws FFmpegRun.UnfinishedException if the input had nothing to play, or a file isn't complete
     */
    void write(boolean mayBeMissing, BooleanSupplier isAbandoned)
            throws IOException, FFmpegRun.UnfinishedException, FFmpegRun.AbandonedException {
        if (mayBeMissing && !plan.mediaFolders().stream().map(plan.folder()::resolve)
                .allMatch(HlsTrackFiles::areComplete)) {
            LOG.debug("{} was stopped too early to be played.", plan.folder());
            return;
        }
        checkTracks();
        encryptTracks(isAbandoned);
        Map<String, HlsTrackFiles> files = readTracks();
        requireCodecs(files);
        double seconds = lengthOf(files);
        if (seconds == 0) {
            if (mayBeMissing) {
                LOG.debug("{} was stopped before there was anything to play.", plan.folder());
                return;
            }
            throw new FFmpegRun.UnfinishedException("The input gave no "
                    + (plan.film().isPresent() ? "picture" : "sound") + ", so there is nothing to play. If only a part"
                    + " of it was asked for, that part may start after its end.", null);
        }
        warnAboutLongSegments(files);
        finishTracks(files, seconds);
        writeMaster(plan.folder(), master(files::get));
    }

    /** Without them, the package would look as if it had no picture. */
    private void requireCodecs(Map<String, HlsTrackFiles> files) throws IOException, FFmpegRun.UnfinishedException {
        for (HlsPicture picture : plan.pictures()) {
            String name = plan.folderOf(picture);
            if (!files.containsKey(name) && HlsTrackFiles.readFinished(plan.folder().resolve(name))
                    .filter(track -> track.seconds() > 0).isPresent()) {
                throw new FFmpegRun.UnfinishedException("FFmpeg made the picture in \"" + name
                        + "\", but doesn't say how it is encoded, which players must know. Use segments in FMP4, or a"
                        + " newer FFmpeg.", null);
            }
        }
    }

    /** Only possible if the picture was copied. */
    private void warnAboutLongSegments(Map<String, HlsTrackFiles> files) {
        double longest = files.values().stream().mapToDouble(HlsTrackFiles::longestSegment).max().orElse(0);
        if (longest > MUCH_LONGER * plan.settings().segmentLength().toMillis() / 1000.0) {
            LOG.warn("{} has a segment of {} seconds, because the key frames of the film are far apart. Players start"
                    + " and jump slowly in it. Leave out copyVideo() for shorter ones.", plan.folder(),
                    Math.round(longest));
        }
    }

    /** @throws FFmpegRun.UnfinishedException if a file that FFmpeg wrote isn't complete */
    void checkTracks() throws IOException, FFmpegRun.UnfinishedException {
        for (String name : plan.mediaFolders()) {
            HlsFileCheck.requireComplete(plan.folder(), name, plan.settings().format());
        }
    }

    /** Before anything is measured, because that makes the segments a little larger. */
    void encryptTracks(BooleanSupplier isAbandoned) throws IOException, FFmpegRun.AbandonedException {
        if (plan.settings().key().isPresent()) {
            HlsEncryption encryption = new HlsEncryption(plan.settings().key().get());
            for (String name : plan.mediaFolders()) {
                encryption.encrypt(plan.folder().resolve(name), isAbandoned);
            }
        }
    }

    /** Deletes a package that should be encrypted, but isn't finished, so that nobody can play what is there. */
    void deleteIfReadable() {
        if (plan.settings().key().isPresent() && !Files.exists(plan.folder().resolve(HlsLayout.MASTER))) {
            new HlsFolder(plan.folder()).deletePackage();
        }
    }

    /** What FFmpeg made, by the folder. Audio tracks without sound are missing. */
    Map<String, HlsTrackFiles> readTracks() throws IOException {
        Map<String, HlsTrackFiles> files = new LinkedHashMap<>();
        for (String name : plan.mediaFolders()) {
            HlsTrackFiles.read(plan.folder().resolve(name)).ifPresent(track -> files.put(name, track));
        }
        return files;
    }

    /**
     * Does everything but the master playlist.
     *
     * @param files from {@link #readTracks}
     * @param seconds the length of the film
     */
    void finishTracks(Map<String, HlsTrackFiles> files, double seconds) throws IOException {
        for (HlsTrack<SubtitleStream> track : plan.subtitles()) {
            Path folder = plan.folder().resolve(track.folder());
            Path subtitles = folder.resolve(HlsLayout.SUBTITLES);
            Files.writeString(subtitles, WebVtt.forSegments(Files.readString(subtitles), HlsPlan.START));
            Files.writeString(folder.resolve(HlsLayout.PLAYLIST), subtitlePlaylist(seconds));
        }
        plan.mediaFolders().stream().filter(name -> !files.containsKey(name)).forEach(name -> LOG.warn(
                "{} is left out of the package, because it has no sound.", name));
        for (String name : plan.mediaFolders()) {
            Files.delete(plan.folder().resolve(name).resolve(HlsLayout.CODEC_FILE));
        }
    }

    /** Writes it completely or not at all. */
    static void writeMaster(Path folder, String text) throws IOException {
        Files.writeString(folder.resolve(HlsLayout.UNFINISHED_MASTER), text);
        publishMaster(folder);
    }

    /** Then the list of folders isn't needed, because this one has it too. */
    static void publishMaster(Path folder) throws IOException {
        Files.move(
                folder.resolve(HlsLayout.UNFINISHED_MASTER), folder.resolve(HlsLayout.MASTER),
                StandardCopyOption.ATOMIC_MOVE);
        Path record = folder.resolve(HlsLayout.RECORD);
        try {
            Files.deleteIfExists(record);
        } catch (IOException e) {
            // That does no harm.
            LOG.debug("{} stays.", record, e);
        }
    }

    /** That of the picture, or without one that of the longest sound; 0 if there is none. */
    private double lengthOf(Map<String, HlsTrackFiles> files) {
        List<String> deciding = plan.film().isPresent()
                ? List.of(plan.folderOf(plan.pictures().getFirst())) : plan.mediaFolders();
        return deciding.stream().map(files::get).filter(Objects::nonNull)
                .mapToDouble(HlsTrackFiles::seconds).max().orElse(0);
    }

    /** One segment for the whole film. */
    static String subtitlePlaylist(double seconds) {
        return lines(
                "#EXTM3U",
                "#EXT-X-VERSION:3",
                "#EXT-X-TARGETDURATION:" + (long) Math.ceil(seconds),
                "#EXT-X-MEDIA-SEQUENCE:0",
                "#EXT-X-PLAYLIST-TYPE:VOD",
                String.format(Locale.ROOT, "#EXTINF:%.6f,", seconds),
                HlsLayout.SUBTITLES,
                "#EXT-X-ENDLIST");
    }

    /** @param files what FFmpeg made in the folder with this name; null if it is an audio track without sound */
    String master(Function<String, HlsTrackFiles> files) {
        List<String> lines = new ArrayList<>(List.of(
                "#EXTM3U",
                "#EXT-X-VERSION:" + plan.settings().format().playlistVersion()));
        if (plan.film().isEmpty() || !plan.settings().copiesVideo()) {
            // Nobody knows that of the key frames of a film.
            lines.add("#EXT-X-INDEPENDENT-SEGMENTS");
        }
        List<HlsTrack<AudioStream>> audible = HlsTrack.withDefault(plan.audio().stream()
                .filter(track -> files.apply(track.folder()) != null)
                .toList());
        Optional<HlsTrack<AudioStream>> played =
                audible.stream().filter(track -> plan.film().isEmpty() && track.isDefault()).findFirst();
        audible.forEach(track -> {
            HlsTag line = audio(track);
            // Its address is given below. With the address in both places, hls.js goes on with this track when another
            // is picked.
            lines.add((played.filter(track::equals).isPresent() ? line.without("URI") : line).toString());
        });
        plan.subtitles().forEach(track -> lines.add(subtitles(track).toString()));
        List<HlsTrackFiles> audio =
                audible.stream().map(HlsTrack::folder).map(files).toList();
        inOrderForPlayers().forEach(picture -> {
            String folder = plan.folderOf(picture);
            lines.add(variant(Optional.of(picture), audio, files));
            lines.add(HlsLayout.address(folder, HlsLayout.PLAYLIST));
        });
        played.ifPresent(track -> {
            lines.add(variant(Optional.empty(), audio, files));
            lines.add(HlsLayout.address(track.folder(), HlsLayout.PLAYLIST));
        });
        // Last, so that a playlist that is cut off has no complete list.
        lines.addAll(plan.record().lines());
        return lines(lines.toArray(String[]::new));
    }

    private List<HlsPicture> inOrderForPlayers() {
        if (plan.pictures().isEmpty()) {
            return List.of();
        }
        HlsPicture first = plan.pictures().stream()
                .filter(picture -> picture.size().compareTo(FIRST) >= 0)
                .findFirst()
                .orElse(plan.pictures().getLast());
        return plan.pictures().stream()
                .sorted(Comparator.comparing(picture -> !picture.equals(first)))
                .toList();
    }

    /** What players can choose by their connection. The sound counts with the highest rate of any track. */
    private String variant(
            Optional<HlsPicture> picture, List<HlsTrackFiles> audio, Function<String, HlsTrackFiles> files) {
        Optional<HlsTrackFiles> video = picture.map(plan::folderOf).map(files);
        double usual = plan.settings().segmentLength().toMillis() / 1000.0;
        long peak = video.map(track -> track.peakRate(usual)).orElse(0L)
                + audio.stream().mapToLong(track -> track.peakRate(usual)).max().orElse(0);
        long average = video.map(HlsTrackFiles::averageRate).orElse(0L)
                + audio.stream().mapToLong(HlsTrackFiles::averageRate).max().orElse(0);
        HlsTag attributes = new HlsTag(HlsTag.VARIANT)
                .plain("BANDWIDTH", Math.max(peak, average))
                .plain("AVERAGE-BANDWIDTH", average);
        picture.map(HlsPicture::dimensions).ifPresent(size -> {
            attributes.plain("RESOLUTION", size.width() + "x" + size.height());
            plan.frameRate().ifPresent(
                    rate -> attributes.plain("FRAME-RATE", String.format(Locale.ROOT, "%.3f", rate)));
        });
        attributes.quoted("CODECS", Stream.concat(video.stream(), audio.stream())
                .map(HlsTrackFiles::codec).distinct().collect(Collectors.joining(",")));
        if (!audio.isEmpty()) {
            attributes.quoted(AUDIO, AUDIO_GROUP);
        }
        if (!plan.subtitles().isEmpty()) {
            attributes.quoted(SUBTITLES, SUBTITLE_GROUP);
        }
        return attributes.toString();
    }

    HlsTag audio(HlsTrack<AudioStream> track) {
        return media(AUDIO, AUDIO_GROUP, track)
                .quoted("CHANNELS", plan.layoutOf(track.stream()).channels())
                .quoted("URI", HlsLayout.address(track.folder(), HlsLayout.PLAYLIST));
    }

    static HlsTag subtitles(HlsTrack<SubtitleStream> track) {
        return media(SUBTITLES, SUBTITLE_GROUP, track)
                .plain("FORCED", yesOrNo(track.stream().dispositions().contains(Disposition.FORCED)))
                .quoted("URI", HlsLayout.address(track.folder(), HlsLayout.PLAYLIST));
    }

    private static HlsTag media(String type, String group, HlsTrack<?> track) {
        HlsTag attributes = new HlsTag(HlsTag.TRACK)
                .plain("TYPE", type)
                .quoted("GROUP-ID", group)
                .quoted("NAME", track.name());
        track.language().ifPresent(language -> attributes.quoted("LANGUAGE", language.code()));
        return attributes.plain("DEFAULT", yesOrNo(track.isDefault())).plain("AUTOSELECT", yesOrNo(true));
    }

    private static String yesOrNo(boolean value) {
        return value ? "YES" : "NO";
    }

    private static String lines(String... lines) {
        return String.join(LINE_BREAK, lines) + LINE_BREAK;
    }
}
