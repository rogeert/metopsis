package com.metopsis.core;

import java.util.Locale;

/** The names in ffprobe's JSON that Metopsis reads. */
enum ProbeKey {
    FORMAT,
    STREAMS,
    CHAPTERS,
    TAGS,
    DISPOSITION,
    SIDE_DATA_LIST,

    FORMAT_NAME,
    DURATION,
    SIZE,
    BIT_RATE,

    INDEX,
    CODEC_TYPE,
    CODEC_NAME,
    WIDTH,
    HEIGHT,
    ROTATION,
    AVG_FRAME_RATE,
    R_FRAME_RATE,
    PIX_FMT,
    FIELD_ORDER,
    COLOR_RANGE,
    COLOR_SPACE,
    COLOR_TRANSFER,
    COLOR_PRIMARIES,
    SAMPLE_RATE,
    CHANNELS,
    CHANNEL_LAYOUT,

    START_TIME,
    END_TIME;

    String text() {
        return name().toLowerCase(Locale.ROOT);
    }
}
