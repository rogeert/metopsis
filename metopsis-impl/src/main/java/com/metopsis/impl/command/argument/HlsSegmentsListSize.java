package com.metopsis.impl.command.argument;


import com.metopsis.api.command.argument.KeyValueArgument;

/**
 * Enumerates HLS playlist list sizes for the -hls_list_size option.
 * 
 * <p>This enum controls how many segments are kept in the HLS playlist file.
 * The ZERO value means unlimited segments will be kept in the playlist,
 * which is typically used for VOD (Video On Demand) scenarios.</p>
 * 
 * <p><strong>Usage example:</strong></p>
 * <pre>{@code
 * HlsSegmentsListSize listSize = HlsSegmentsListSize.ZERO;
 * String key = listSize.getKey();     // Returns "-hls_list_size"
 * String value = listSize.getValue(); // Returns "0"
 * }</pre>
 * 
 * @since 1.0
 */
public enum HlsSegmentsListSize implements KeyValueArgument {
    /** Unlimited segments (typically used for VOD scenarios) */
    ZERO("0");

    public static final String KEY = "-hls_list_size";
    public final String value;

    HlsSegmentsListSize(String value) {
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
