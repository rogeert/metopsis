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

    /** Where new tracks for a finished package are until they are complete. */
    static final String ADDED = "metopsis.added";

    /** How the names of folders begin that a run makes for itself. */
    static final String PRIVATE_NAMES = "metopsis.";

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

    /** Whether a package needs this name for itself. */
    static boolean isReserved(String name) {
        return isTopFile(name) || name.equals(ADDED);
    }

    /** Whether a run may have left this file before it wrote the list of folders. */
    static boolean isBeforeRecord(String name) {
        return name.equals(LOCK) || name.equals(UNFINISHED_RECORD);
    }

    /** Names of folders and files as a player needs them. */
    static String address(String folder, String file) {
        return String.format(Locale.ROOT, "%s/%s", folder, file);
    }
}
