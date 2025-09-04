package com.metopsis.api.io.info.stream;

import com.metopsis.api.io.info.stream.enums.ColorSpace;
import com.metopsis.api.io.info.stream.enums.PixelFormat;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class VideoStream extends Stream {
    private int width;
    private int height;
    private double frameRate;
    private PixelFormat pixelFormat;
    private ColorSpace colorSpace;
    private String profile;
}