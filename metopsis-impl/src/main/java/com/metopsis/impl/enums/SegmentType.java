package com.metopsis.impl.enums;

import lombok.Getter;

@Getter
public enum SegmentType {
    AUDIO(SegmentExtension.AAC), VIDEO(SegmentExtension.TS), SUBTITLES(SegmentExtension.VTT);

    private final SegmentExtension extension;

    SegmentType(SegmentExtension extension) {
        this.extension = extension;
    }

    public static SegmentType fromExtension(String extension) {
        for (SegmentType type : values()) {
            if (type.getExtension().getValue().equalsIgnoreCase(extension)) {
                return type;
            }
        }
        return null;
    }
}
