package com.metopsis.core;

/**
 * Audio codecs that Metopsis can encode with.
 *
 * <p>For any other encoder, use {@link Output#audioEncoder(String)}.
 *
 * <p>A minor version may add constants, so a {@code switch} needs a {@code default}.
 */
public enum AudioCodec {
    /** The usual choice for MP4. */
    AAC("aac", "aac", false),
    /** Plays everywhere. */
    MP3("libmp3lame", "mp3", false),
    /** Best quality for its size; the usual choice for WebM. */
    OPUS("libopus", "opus", false),
    /** For older Ogg and WebM players. */
    VORBIS("libvorbis", "vorbis", false),
    /** Lossless. */
    FLAC("flac", "flac", true),
    /** Lossless, for Apple devices. */
    ALAC("alac", "alac", true),
    /** Dolby Digital. */
    AC3("ac3", "ac3", false),
    /** Dolby Digital Plus. */
    EAC3("eac3", "eac3", false);

    private final String encoder;
    private final String ffprobeName;
    private final boolean lossless;

    AudioCodec(String encoder, String ffprobeName, boolean lossless) {
        this.encoder = encoder;
        this.ffprobeName = ffprobeName;
        this.lossless = lossless;
    }

    String encoder() {
        return encoder;
    }

    /** What ffprobe calls this codec, which can differ from the encoder. */
    String ffprobeName() {
        return ffprobeName;
    }

    boolean isLossless() {
        return lossless;
    }
}
