package com.metopsis.core;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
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

    /** Names the folders of the package. The last to go when it is deleted. */
    static final String RECORD = "metopsis.package";

    static final String UNFINISHED_RECORD = RECORD + ".new";

    private static final String LINES = "p";

    private static final Predicate<String> TOP_FILES =
            Set.of(MASTER, UNFINISHED_MASTER, LOCK, RECORD, UNFINISHED_RECORD)::contains;

    /** The folders of packages from before there was a record. */
    private static final Predicate<String> OLD_MEDIA_FOLDERS =
            matching("video-(2160|1440|1080|720|480|360|240)p|audio-\\d+");
    private static final Predicate<String> OLD_SUBTITLE_FOLDERS = matching("subtitles-\\d+");

    /** What a folder of a package has in it. */
    enum Content {
        /** The segments of a picture size or an audio track, and their playlist. */
        MEDIA("media", "(index\\.m3u8|codec\\.m3u8|init\\.mp4|\\d{5,}\\.(m4s|ts))(\\.tmp)?"),
        SUBTITLES("subtitles", "index\\.m3u8|subtitles\\.vtt");

        private final String text;
        private final Predicate<String> files;

        Content(String text, String files) {
            this.text = text;
            this.files = matching(files);
        }

        static Optional<Content> of(String text) {
            return Stream.of(values()).filter(content -> content.text.equals(text)).findFirst();
        }

        /** As the record calls it. */
        String text() {
            return text;
        }

        boolean mayHave(String file) {
            return files.test(file);
        }
    }

    private HlsLayout() {}

    private static Predicate<String> matching(String pattern) {
        return Pattern.compile(pattern).asMatchPredicate();
    }

    /** Such as {@code 720p}. */
    static String nameOf(HlsSize size) {
        return size.shortSide() + LINES;
    }

    /** Whether a package has a file of this name next to its folders. */
    static boolean isTopFile(String name) {
        return TOP_FILES.test(name);
    }

    /** What is in a folder of a package without a record; empty if such a package has no such folder. */
    static Optional<Content> contentOfOldFolder(String name) {
        if (OLD_MEDIA_FOLDERS.test(name)) {
            return Optional.of(Content.MEDIA);
        }
        return OLD_SUBTITLE_FOLDERS.test(name) ? Optional.of(Content.SUBTITLES) : Optional.empty();
    }

    /** Names of folders and files as a player needs them. */
    static String address(String folder, String file) {
        return String.format(Locale.ROOT, "%s/%s", folder, file);
    }
}
