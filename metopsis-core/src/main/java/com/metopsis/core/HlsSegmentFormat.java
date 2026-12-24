package com.metopsis.core;

/**
 * The file format of the segments in an {@link HlsPackage}.
 *
 * <p>A minor version may add constants, so a {@code switch} needs a {@code default}.
 */
public enum HlsSegmentFormat {
    /** Fragmented MP4. For all players since about 2017. */
    FMP4("fmp4", ".m4s", 7),
    /** MPEG transport stream, for older players. */
    MPEG_TS("mpegts", ".ts", 3);

    private final String ffmpegName;
    private final String ending;
    private final int playlistVersion;

    HlsSegmentFormat(String ffmpegName, String ending, int playlistVersion) {
        this.ffmpegName = ffmpegName;
        this.ending = ending;
        this.playlistVersion = playlistVersion;
    }

    String ffmpegName() {
        return ffmpegName;
    }

    /** How the names of the segments end. */
    String ending() {
        return ending;
    }

    /** The version of HLS that a player must know for it. */
    int playlistVersion() {
        return playlistVersion;
    }
}
