package com.metopsis.impl.command.argument;

import com.metopsis.api.command.argument.KeyValueArgument;

/**
 * Enumerates typical HLS segment durations (in seconds) for the -hls_time option.
 * 
 * <p>These predefined durations are commonly used for HLS playlists. Shorter segments reduce latency
 * at the cost of more segments and overhead; longer segments are more efficient for VOD.</p>
 * 
 * <p><strong>Usage example:</strong></p>
 * <pre>{@code
 * HlsSegmentTime time = HlsSegmentTime.S_6;
 * String key = time.getKey();     // Returns "-hls_time"
 * String value = time.getValue(); // Returns "6"
 * }</pre>
 * 
 * @since 1.0
 */
public enum HlsSegmentTime implements KeyValueArgument {
    /** 2-second segments (very low latency, high overhead) */
    S_2("2"),
    /** 3-second segments (low latency) */
    S_3("3"),
    /** 5-second segments (balanced) */
    S_5("5"),
    /** 6-second segments (Apple's recommendation) */
    S_6("6"),
    /** 7-second segments */
    S_7("7"),
    /** 10-second segments (standard for VOD) */
    S_10("10"),
    /** 30-second segments (long segments for efficiency) */
    S_30("30"),
    /** 60-second segments (1 minute) */
    S_60("60"),
    /** 120-second segments (2 minutes) */
    S_120("120");

    public static final String KEY = "-hls_time";
    public final String value;

    HlsSegmentTime(String value) {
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
     * Finds an HlsSegmentTime by its numeric value in seconds.
     * 
     * @param seconds the segment duration in seconds
     * @return matching HlsSegmentTime or null if not found
     */
    public static HlsSegmentTime fromSeconds(int seconds) {
        String target = String.valueOf(seconds);
        for (HlsSegmentTime time : values()) {
            if (time.value.equals(target)) {
                return time;
            }
        }
        return null;
    }

    /**
     * Gets the numeric value of this segment time in seconds.
     * 
     * @return segment duration in seconds
     */
    public int getSeconds() {
        return Integer.parseInt(value);
    }
}
