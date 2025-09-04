package com.metopsis.impl.enums;

import lombok.Getter;

@Getter
public enum VideoResolution {
    RES_144("256x144", 95000),
    RES_240("426x240", 150000),
    RES_360("640x360", 400000),
    RES_480("854x480", 750000),
    RES_720("1280x720", 1500000),
    RES_1080("1920x1080", 3000000),
    RES_1440("2560x1440", 6000000),
    RES_2160("3840x2160", 12000000);

    private final String resolution;
    private final long bandwidth;


    VideoResolution(String resolution, long bandwidth) {
        this.resolution = resolution;
        this.bandwidth = bandwidth;
    }

    public static VideoResolution fromResolution(String resolution) {
        for (VideoResolution value : values()) {
            if (value.resolution.equals(resolution)) {
                return value;
            }
        }
        return null;
    }

}
