package com.metopsis.impl.command.argument;


import com.metopsis.api.command.argument.KeyValueArgument;

/**
 * Enumerates supported audio codecs with their FFmpeg codec names.
 * Used to set the audio codec via the -c:a flag.
 * 
 * <p>This enum provides a comprehensive list of audio codecs supported by FFmpeg,
 * including lossy formats (AAC, MP3, AC3), lossless formats (FLAC, ALAC), and
 * open-source alternatives (Opus, Vorbis).</p>
 * 
 * <p><strong>Usage example:</strong></p>
 * <pre>{@code
 * AudioCodec codec = AudioCodec.AAC;
 * String key = codec.getKey();     // Returns "-c:a"
 * String value = codec.getValue(); // Returns "aac"
 * }</pre>
 * 
 * @since 1.0
 */
public enum AudioCodec implements KeyValueArgument {
    /** Advanced Audio Coding (AAC) - widely supported, good quality */
    AAC("aac"),
    /** Dolby Digital AC-3 - surround sound codec */
    AC3("ac3"),
    /** MPEG-1 Audio Layer III (MP3) - widely compatible */
    MP3("mp3"),
    /** Opus - modern, high-efficiency codec */
    OPUS("libopus"),
    /** Vorbis - open-source, good quality */
    VORBIS("libvorbis"),
    /** Free Lossless Audio Codec (FLAC) */
    FLAC("flac"),
    /** Apple Lossless Audio Codec (ALAC) */
    ALAC("alac"),
    /** Uncompressed 16-bit PCM audio in WAV format */
    WAV("pcm_s16le");

    public static final String KEY = "-c:a";
    public final String value;

    AudioCodec(String value) {
        this.value = value;
    }

    @Override
    public String getKey() {
        return KEY;
    }

    @Override
    public String getValue() {
        return value;
    }
}
