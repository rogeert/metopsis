package com.metopsis.impl.command.argument;


import com.metopsis.api.command.argument.KeyValueArgument;

/**
 * Enumerates common video scaling filters (width x height) for the -vf scale filter.
 * 
 * <p>This enum provides predefined video scaling filters for common resolutions,
 * from 360p to 4K. The ORIGINAL option maintains the source video dimensions
 * while allowing FFmpeg to handle aspect ratio preservation.</p>
 * 
 * <p><strong>Usage example:</strong></p>
 * <pre>{@code
 * VideoScaleFilter scale = VideoScaleFilter.S_1920_1080;
 * String key = scale.getKey();     // Returns "-vf"
 * String value = scale.getValue(); // Returns "scale=1920:1080"
 * int width = scale.getWidth();    // Returns 1920
 * int height = scale.getHeight();  // Returns 1080
 * }</pre>
 * 
 * @since 1.0
 */
public enum VideoScaleFilter implements KeyValueArgument {
    S_640_360("scale=640:360"),
    S_854_480("scale=854:480"),
    S_1280_720("scale=1280:720"),
    S_1920_1080("scale=1920:1080"),
    S_2560_1440("scale=2560:1440"),
    S_3840_2160("scale=3840:2160"),
    ORIGINAL("scale=-1:-1");

     public static final String KEY = "-vf";
     private final String value;

    VideoScaleFilter(String value) {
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
     * Returns filter output width.
     * @return width in pixels, or -1 for ORIGINAL scale (maintains aspect ratio)
     * @throws IllegalStateException if the scale format is invalid
     */
    public int getWidth() {
        if (this == ORIGINAL) {
            return -1;
        }
        try {
            return Integer.parseInt(value.split(":")[0].split("=")[1]);
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            throw new IllegalStateException("Invalid scale format: " + value, e);
        }
    }

    /**
     * Returns filter output height.
     * @return height in pixels, or -1 for ORIGINAL scale (maintains aspect ratio)
     * @throws IllegalStateException if the scale format is invalid
     */
    public int getHeight() {
        if (this == ORIGINAL) {
            return -1;
        }
        try {
            return Integer.parseInt(value.split(":")[1]);
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            throw new IllegalStateException("Invalid scale format: " + value, e);
        }
    }

    /**
     * Creates a VideoScaleFilter for the given resolution. Returns null if not found.
     * 
     * @param width the desired width
     * @param height the desired height
     * @return matching VideoScaleFilter or null if not found
     */
    public static VideoScaleFilter fromResolution(int width, int height) {
        for (VideoScaleFilter filter : values()) {
            if (filter != ORIGINAL && filter.getWidth() == width && filter.getHeight() == height) {
                return filter;
            }
        }
        return null;
    }

    /**
     * Checks if a resolution is supported by this enum.
     * 
     * @param width the width to check
     * @param height the height to check
     * @return true if the resolution is supported
     */
    public static boolean isResolutionSupported(int width, int height) {
        return fromResolution(width, height) != null;
    }
}
