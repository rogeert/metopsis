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
import java.util.function.Function;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Writes the playlists that FFmpeg doesn't: those of the subtitles, and the master playlist at the very end. */
final class HlsPlaylists {

    private static final Logger LOG = LoggerFactory.getLogger(HlsPlaylists.class);

    /** Players start with the first size, so that one should fit a usual connection. */
    private static final HlsSize FIRST = HlsSize.P720;

    private static final String AUDIO_GROUP = "audio";
    private static final String SUBTITLE_GROUP = "subtitles";
    private static final String LINE_BREAK = "\n";

    private final HlsPlan plan;

    HlsPlaylists(HlsPlan plan) {
        this.plan = plan;
    }

    /**
     * Completes the package after FFmpeg has ended properly.
     *
     * @param mayBeMissing whether FFmpeg was stopped, perhaps before it wrote anything. Then there is nothing to do
     * @throws FFmpegRun.UnfinishedException if the input had no picture
     */
    void write(boolean mayBeMissing) throws IOException, FFmpegRun.UnfinishedException {
        Map<String, HlsTrackFiles> files = new LinkedHashMap<>();
        for (String name : plan.mediaFolders()) {
            Path folder = plan.folder().resolve(name);
            if (mayBeMissing && !HlsTrackFiles.areComplete(folder)) {
                LOG.debug("{} was stopped too early to be played.", plan.folder());
                return;
            }
            HlsTrackFiles.read(folder).ifPresent(track -> files.put(name, track));
        }
        HlsTrackFiles largest = files.get(HlsLayout.folderOf(plan.pictures().getFirst()));
        if (largest == null) {
            if (mayBeMissing) {
                LOG.debug("{} was stopped before the first picture.", plan.folder());
                return;
            }
            throw new FFmpegRun.UnfinishedException("The input gave no picture, so there is nothing to play. If only a"
                    + " part of it was asked for, that part may start after its end.", null);
        }
        double seconds = largest.seconds();
        for (HlsTrack<SubtitleStream> track : plan.subtitles()) {
            Path folder = plan.folder().resolve(HlsLayout.subtitleFolder(track));
            Path subtitles = folder.resolve(HlsLayout.SUBTITLES);
            Files.writeString(subtitles, WebVtt.forSegments(Files.readString(subtitles), HlsPlan.START));
            Files.writeString(folder.resolve(HlsLayout.PLAYLIST), subtitlePlaylist(seconds));
        }
        plan.mediaFolders().stream().filter(name -> !files.containsKey(name)).forEach(name -> LOG.warn(
                "{} is left out of the package in {}, because it has no sound.", name, plan.folder()));
        for (String name : plan.mediaFolders()) {
            Files.delete(plan.folder().resolve(name).resolve(HlsLayout.CODEC_FILE));
        }
        Path unfinished = plan.folder().resolve(HlsLayout.UNFINISHED_MASTER);
        Files.writeString(unfinished, master(files::get));
        Files.move(unfinished, plan.folder().resolve(HlsLayout.MASTER), StandardCopyOption.ATOMIC_MOVE);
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
                "#EXT-X-VERSION:" + plan.settings().format().playlistVersion(),
                "#EXT-X-INDEPENDENT-SEGMENTS"));
        List<HlsTrack<AudioStream>> audible = HlsTrack.withDefault(plan.audio().stream()
                .filter(track -> files.apply(HlsLayout.audioFolder(track)) != null)
                .toList());
        audible.forEach(track -> lines.add(audio(track)));
        plan.subtitles().forEach(track -> lines.add(subtitles(track)));
        List<HlsTrackFiles> audio =
                audible.stream().map(HlsLayout::audioFolder).map(files).toList();
        inOrderForPlayers().forEach(picture -> {
            String folder = HlsLayout.folderOf(picture);
            lines.add(picture(picture, files.apply(folder), audio));
            lines.add(HlsLayout.address(folder, HlsLayout.PLAYLIST));
        });
        return lines(lines.toArray(String[]::new));
    }

    private List<HlsPicture> inOrderForPlayers() {
        HlsPicture first = plan.pictures().stream()
                .filter(picture -> picture.size().compareTo(FIRST) >= 0)
                .findFirst()
                .orElse(plan.pictures().getLast());
        return plan.pictures().stream()
                .sorted(Comparator.comparing(picture -> !picture.equals(first)))
                .toList();
    }

    private String picture(HlsPicture picture, HlsTrackFiles video, List<HlsTrackFiles> audio) {
        double usual = plan.settings().segmentLength().toMillis() / 1000.0;
        long peak = video.peakRate(usual)
                + audio.stream().mapToLong(track -> track.peakRate(usual)).max().orElse(0);
        long average = video.averageRate()
                + audio.stream().mapToLong(HlsTrackFiles::averageRate).max().orElse(0);
        String codecs = String.join(",", Stream.concat(Stream.of(video), audio.stream())
                .map(HlsTrackFiles::codec).distinct().toList());
        Attributes attributes = new Attributes("#EXT-X-STREAM-INF:")
                .plain("BANDWIDTH", Math.max(peak, average))
                .plain("AVERAGE-BANDWIDTH", average)
                .plain("RESOLUTION", picture.dimensions().width() + "x" + picture.dimensions().height());
        plan.frameRate().ifPresent(rate -> attributes.plain("FRAME-RATE", String.format(Locale.ROOT, "%.3f", rate)));
        attributes.quoted("CODECS", codecs);
        if (!audio.isEmpty()) {
            attributes.quoted("AUDIO", AUDIO_GROUP);
        }
        if (!plan.subtitles().isEmpty()) {
            attributes.quoted("SUBTITLES", SUBTITLE_GROUP);
        }
        return attributes.toString();
    }

    private static String audio(HlsTrack<AudioStream> track) {
        return media("AUDIO", AUDIO_GROUP, track)
                .quoted("CHANNELS", HlsPlan.channelsOf(track.stream()))
                .quoted("URI", HlsLayout.address(HlsLayout.audioFolder(track), HlsLayout.PLAYLIST))
                .toString();
    }

    private static String subtitles(HlsTrack<SubtitleStream> track) {
        return media("SUBTITLES", SUBTITLE_GROUP, track)
                .plain("FORCED", yesOrNo(track.stream().dispositions().contains(Disposition.FORCED)))
                .quoted("URI", HlsLayout.address(HlsLayout.subtitleFolder(track), HlsLayout.PLAYLIST))
                .toString();
    }

    private static Attributes media(String type, String group, HlsTrack<?> track) {
        Attributes attributes = new Attributes("#EXT-X-MEDIA:")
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

    /** The part of a line after its tag. */
    private static final class Attributes {

        private final String tag;
        private final List<String> attributes = new ArrayList<>();

        Attributes(String tag) {
            this.tag = tag;
        }

        Attributes plain(String name, Object value) {
            attributes.add(name + "=" + value);
            return this;
        }

        Attributes quoted(String name, Object value) {
            attributes.add(name + "=\"" + value + "\"");
            return this;
        }

        @Override
        public String toString() {
            return tag + String.join(",", attributes);
        }
    }
}
