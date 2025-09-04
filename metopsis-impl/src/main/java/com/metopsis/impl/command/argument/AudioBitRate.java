package com.metopsis.impl.command.argument;

import com.metopsis.api.command.argument.KeyValueArgument;

/**
 * Enumerates common audio bitrates for FFmpeg (-b:a) flag.
 * 
 * <p>This enum provides predefined audio bitrate values commonly used in audio encoding,
 * ranging from 32 kbps to 1280 kbps. These bitrates are suitable for various audio quality
 * requirements from low-quality speech to high-quality music encoding.</p>
 * 
 * <p><strong>Usage example:</strong></p>
 * <pre>{@code
 * AudioBitRate bitrate = AudioBitRate.B_128K;
 * String key = bitrate.getKey();     // Returns "-b:a"
 * String value = bitrate.getValue(); // Returns "128k"
 * }</pre>
 * 
 * @since 1.0
 */
public enum AudioBitRate implements KeyValueArgument {
    B_32K("32k"),
    B_64K("64k"),
    B_96K("96k"),
    B_128K("128k"),
    B_192K("192k"),
    B_256K("256k"),
    B_320K("320k"),
    B_384K("384k"),
    B_448K("448k"),
    B_512K("512k"),
    B_640K("640k"),
    B_768K("768k"),
    B_896K("896k"),
    B_1024K("1024k"),
    B_1152K("1152k"),
    B_1280K("1280k");

    public static final String KEY = "-b:a";
    public final String value;

    AudioBitRate(String value) {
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

    /**
     * Attempts to parse a string into an AudioBitRate enum value by matching the bitrate value.
     * Returns null if no matching value is found.
     */
    public static AudioBitRate fromValue(String value) {
        if (value == null) return null;
        for (AudioBitRate br : values()) {
            if (br.value.equalsIgnoreCase(value)) {
                return br;
            }
        }
        return null;
    }

    /**
     * Checks if the provided bitrate value is supported by this enum.
     */
    public static boolean isValid(String value) {
        return fromValue(value) != null;
    }
}
