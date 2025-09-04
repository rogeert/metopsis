package com.metopsis.impl.enums;

import lombok.Getter;

@Getter
public enum VideoQuality {
    Q_2160P(VideoResolution.RES_2160),
    Q_1440P(VideoResolution.RES_1440),
    Q_1080P(VideoResolution.RES_1080),
    Q_720P(VideoResolution.RES_720),
    Q_480P(VideoResolution.RES_480),
    Q_360P(VideoResolution.RES_360),
    Q_240P(VideoResolution.RES_240);

    private final VideoResolution resolution;

    VideoQuality(VideoResolution resolution) {
        this.resolution = resolution;
    }

    public static VideoQuality fromString(String quality) {
        return switch (quality.toLowerCase()) {
            case "q_2160p" -> Q_2160P;
            case "q_1440p" -> Q_1440P;
            case "q_1080p" -> Q_1080P;
            case "q_720p" -> Q_720P;
            case "q_480p" -> Q_480P;
            case "q_360p" -> Q_360P;
            case "q_240p" -> Q_240P;
            default -> null;
        };
    }
}
