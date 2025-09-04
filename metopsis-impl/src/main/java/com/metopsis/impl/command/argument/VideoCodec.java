package com.metopsis.impl.command.argument;


import com.metopsis.api.command.argument.KeyValueArgument;
import lombok.Getter;

import java.util.Arrays;
import java.util.List;

/**
 * Enumerates supported video codecs with their FFmpeg names, including hardware-accelerated variants.
 * Used with the -c:v flag.
 */
public enum VideoCodec implements KeyValueArgument {
    H265("libx265",false),
    H264("libx264", false),
    MPEG2("mpeg2video", false),
    VP8("libvpx", false),
    VP9("libvpx-vp9", false),
    AV1("libaom-av1", false),
    MPEG1("mpeg1video", false),
    PRORES("prores", false),
    DNXHD("dnxhd", false),
    THEORA("libtheora", false),
    // VIDEO ACCELERATED
    VIDEO_ACC_H264_NVENC("h264_nvenc", true),
    VIDEO_ACC_H264_QSV("h264_qsv", true),
    VIDEO_ACC_H264_VIDEOTOOLBOX("h264_videotoolbox", true),
    VIDEO_ACC_H265_NVENC("hevc_nvenc", true),
    VIDEO_ACC_H265_QSV("hevc_qsv", true),
    VIDEO_ACC_H265_VIDEOTOOLBOX("hevc_videotoolbox", true),
    VIDEO_ACC_VP9_VIDEOTOOLBOX("vp9_videotoolbox", true),
    VIDEO_ACC_AV1_VIDEOTOOLBOX("av1_videotoolbox", true),
    VIDEO_ACC_H264_AMF("h264_amf", true),
    VIDEO_ACC_H265_AMF("hevc_amf", true),
    VIDEO_ACC_H264_VAAPI("h264_vaapi", true),
    VIDEO_ACC_H265_VAAPI("hevc_vaapi", true),
    VIDEO_ACC_VP9_VAAPI("vp9_vaapi", true),
    VIDEO_ACC_AV1_VAAPI("av1_vaapi", true),
    VIDEO_ACC_VP9_QSV("vp9_qsv", true),
    VIDEO_ACC_AV1_QSV("av1_qsv", true),
    VIDEO_ACC_AV1_NVENC("av1_nvenc", true);


    private static final String KEY = "-c:v";
    private final String value;
    @Getter
    private final boolean hardwareAccelerated;


    VideoCodec(String value, boolean hardwareAccelerated) {
        this.value = value;
        this.hardwareAccelerated = hardwareAccelerated;
    }

    @Override
    public String getKey() {
        return KEY;
    }

    @Override
    public String getValue() {
        return value;
    }

    public List<VideoCodec> getHardwareAcceleratedVideoCodecs(){
        return Arrays.stream(VideoCodec.values()).filter(VideoCodec::isHardwareAccelerated).toList();
    }

    public List<VideoCodec> getNonHardwareAcceleratedVideoCodecs(){
        return Arrays.stream(VideoCodec.values()).filter(vc -> !vc.isHardwareAccelerated()).toList();
    }
}
