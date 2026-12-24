package com.metopsis.core;

import java.util.Arrays;

/**
 * Common ways to store the pixels of a video.
 *
 * <p>A minor version may add constants, so a {@code switch} needs a {@code default}.
 */
public enum PixelFormat {
    /** 8 bits, 4:2:0. The one that every player supports. */
    YUV420P("yuv420p"),
    /** 8 bits, 4:2:2. */
    YUV422P("yuv422p"),
    /** 8 bits, 4:4:4. */
    YUV444P("yuv444p"),
    /** 10 bits, 4:2:0. Usual for HDR. */
    YUV420P10("yuv420p10le"),
    /** 10 bits, 4:2:2. */
    YUV422P10("yuv422p10le"),
    /** 10 bits, 4:4:4. */
    YUV444P10("yuv444p10le"),
    /** 8 bits, 4:2:0, in the layout that graphics cards use. */
    NV12("nv12"),
    /** 10 bits, 4:2:0, in the layout that graphics cards use. */
    P010("p010le");

    private final String ffmpegName;

    PixelFormat(String ffmpegName) {
        this.ffmpegName = ffmpegName;
    }

    static PixelFormat named(String ffmpegName) {
        return Arrays.stream(values()).filter(format -> format.ffmpegName.equals(ffmpegName)).findFirst().orElseThrow();
    }

    String ffmpegName() {
        return ffmpegName;
    }
}
