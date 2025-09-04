package com.metopsis.impl.mapper.stream;

import com.metopsis.api.io.info.stream.VideoStream;
import com.metopsis.api.io.info.stream.enums.ColorSpace;
import com.metopsis.api.io.info.stream.enums.PixelFormat;
import com.metopsis.api.util.EnumUtils;
import lombok.NonNull;

public class VideoStreamMapper extends StreamMapper<VideoStream> {

    public VideoStreamMapper() {
        super();
    }

    @Override
    public VideoStream map(com.github.kokorin.jaffree.ffprobe.@NonNull Stream stream){
        this.stream = new VideoStream();
        super.map(stream);
        this.stream.setCodecName(stream.getCodecName());
        this.stream.setColorSpace(EnumUtils.fromValue(stream.getColorSpace(), ColorSpace.class));
        this.stream.setHeight(stream.getHeight());
        this.stream.setWidth(stream.getWidth());
        this.stream.setFrameRate(stream.getAvgFrameRate().doubleValue());
        this.stream.setProfile(stream.getProfile());
        this.stream.setPixelFormat(EnumUtils.fromValue(stream.getPixFmt(), PixelFormat.class));

        return this.stream;
    }
}
