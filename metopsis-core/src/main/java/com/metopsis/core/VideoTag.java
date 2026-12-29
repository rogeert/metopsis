package com.metopsis.core;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/** The name of a video codec in an MP4 or MOV file. */
final class VideoTag {

    /** Players of Apple accept H.265 only under this name, and FFmpeg takes another. */
    static final String H265 = "hvc1";

    private static final Set<String> FORMATS = Set.of(Container.MP4.ffmpegName(), Container.MOV.ffmpegName());
    private static final List<String> ENDINGS = List.of(".mp4", ".m4v", ".mov");

    private VideoTag() {}

    /** @param format what the caller chose; without it, the ending of the target decides */
    static boolean isIn(Optional<String> format, String target) {
        String name = target.toLowerCase(Locale.ROOT);
        return format.map(FORMATS::contains).orElseGet(() -> ENDINGS.stream().anyMatch(name::endsWith));
    }
}
