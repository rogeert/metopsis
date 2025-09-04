package com.metopsis.impl.enums;

import lombok.Getter;

@Getter
public enum SegmentExtension {
    TS(".ts"),
    AAC(".aac"),
    VTT(".vtt");

    private final String value;

    SegmentExtension(String value) {
        this.value = value;
    }

}
