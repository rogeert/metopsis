package com.metopsis.core;

import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The names in an HLS package. */
final class HlsLayout {

    static final String MASTER = "master.m3u8";

    /** Until the master playlist is complete. */
    static final String UNFINISHED_MASTER = MASTER + ".new";

    /** Locked while a run writes to the folder. */
    static final String LOCK = "metopsis.lock";

    static final String PLAYLIST = "index.m3u8";
    static final String START_FILE = "init.mp4";
    static final String SUBTITLES = "subtitles.vtt";

    /** FFmpeg's own master playlist for one track, which tells the codec. Deleted at the end. */
    static final String CODEC_FILE = "codec.m3u8";

    /** FFmpeg puts the number of the segment here. */
    static final String SEGMENT_NUMBER = "%05d";

    private static final String VIDEO = "video-";
    private static final String AUDIO = "audio-";
    private static final String SUBTITLE = "subtitles-";
    private static final String LINES = "p";

    private static final Predicate<String> MEDIA_FILES = matching(
            "(index\\.m3u8|codec\\.m3u8|init\\.mp4|\\d{5,}\\.(m4s|ts))(\\.tmp)?");
    private static final Predicate<String> SUBTITLE_FILES = matching("index\\.m3u8|subtitles\\.vtt");
    private static final Predicate<String> TOP_FILES = matching("master\\.m3u8(\\.new)?");

    /** Which files belong into which folders. */
    private static final Map<Predicate<String>, Predicate<String>> FOLDERS = Map.of(
            Stream.of(HlsSize.values()).map(HlsLayout::folderOf).collect(Collectors.toSet())::contains, MEDIA_FILES,
            matching("audio-\\d+"), MEDIA_FILES,
            matching("subtitles-\\d+"), SUBTITLE_FILES);

    private HlsLayout() {}

    private static Predicate<String> matching(String pattern) {
        return Pattern.compile(pattern).asMatchPredicate();
    }

    static String folderOf(HlsPicture picture) {
        return folderOf(picture.size());
    }

    private static String folderOf(HlsSize size) {
        return VIDEO + size.shortSide() + LINES;
    }

    static String audioFolder(HlsTrack<AudioStream> track) {
        return AUDIO + track.number();
    }

    static String subtitleFolder(HlsTrack<SubtitleStream> track) {
        return SUBTITLE + track.number();
    }

    static boolean isTopFile(String name) {
        return TOP_FILES.test(name);
    }

    static boolean isFolder(String name) {
        return FOLDERS.keySet().stream().anyMatch(folder -> folder.test(name));
    }

    static boolean isFileIn(String folder, String name) {
        return FOLDERS.entrySet().stream()
                .anyMatch(entry -> entry.getKey().test(folder) && entry.getValue().test(name));
    }

    /** Names of folders and files as a player needs them. */
    static String address(String folder, String file) {
        return String.format(Locale.ROOT, "%s/%s", folder, file);
    }
}
