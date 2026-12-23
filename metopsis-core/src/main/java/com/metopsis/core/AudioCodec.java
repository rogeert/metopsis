package com.metopsis.core;

/**
 * Audio codecs that Metopsis can encode with.
 *
 * <p>For any other encoder, use {@link Output#audioEncoder(String)}.
 */
public enum AudioCodec {
    /** The usual choice for MP4. */
    AAC("aac", false),
    /** Plays everywhere. */
    MP3("libmp3lame", false),
    /** Best quality for its size; the usual choice for WebM. */
    OPUS("libopus", false),
    /** For older Ogg and WebM players. */
    VORBIS("libvorbis", false),
    /** Lossless. */
    FLAC("flac", true),
    /** Lossless, for Apple devices. */
    ALAC("alac", true),
    /** Dolby Digital. */
    AC3("ac3", false),
    /** Dolby Digital Plus. */
    EAC3("eac3", false);

    private final String encoder;
    private final boolean lossless;

    AudioCodec(String encoder, boolean lossless) {
        this.encoder = encoder;
        this.lossless = lossless;
    }

    String encoder() {
        return encoder;
    }

    boolean isLossless() {
        return lossless;
    }
}
