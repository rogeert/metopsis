package com.metopsis.impl.enums;

import lombok.Getter;

public enum SubtitleFormat {
    SINGLE("srt"),
    CHUNKED("vtt");

    @Getter
    private final String extension;

    SubtitleFormat(String extension) {
        this.extension = extension;
    }

}
