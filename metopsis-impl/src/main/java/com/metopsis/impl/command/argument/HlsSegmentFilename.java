package com.metopsis.impl.command.argument;


import com.metopsis.api.command.argument.KeyValueArgument;
import com.metopsis.impl.enums.SegmentExtension;

import static com.metopsis.impl.utils.SegmentFilePatterns.*;

/**
 * Enumerates HLS segment filename patterns and their corresponding extensions.
 * Values combine a pattern with a SegmentExtension and expose the -hls_segment_filename option.
 */
public enum HlsSegmentFilename implements KeyValueArgument {
    TS_SEGMENT_FILENAME_1_FIGURE(FIGURES_1, SegmentExtension.TS),
    TS_SEGMENT_FILENAME_2_FIGURES(FIGURES_2, SegmentExtension.TS),
    TS_SEGMENT_FILENAME_3_FIGURES(FIGURES_3, SegmentExtension.TS),
    TS_SEGMENT_FILENAME_4_FIGURES(FIGURES_4, SegmentExtension.TS),
    TS_SEGMENT_FILENAME_5_FIGURES(FIGURES_5, SegmentExtension.TS),
    AAC_SEGMENT_FILENAME_1_FIGURE(FIGURES_1, SegmentExtension.TS),
    AAC_SEGMENT_FILENAME_2_FIGURES(FIGURES_2, SegmentExtension.TS),
    AAC_SEGMENT_FILENAME_3_FIGURES(FIGURES_3, SegmentExtension.TS),
    AAC_SEGMENT_FILENAME_4_FIGURES(FIGURES_4, SegmentExtension.TS),
    AAC_SEGMENT_FILENAME_5_FIGURES(FIGURES_5, SegmentExtension.TS),
    VTT_SEGMENT_FILENAME_1_FIGURE(FIGURES_1, SegmentExtension.VTT),
    VTT_SEGMENT_FILENAME_2_FIGURES(FIGURES_2, SegmentExtension.VTT),
    VTT_SEGMENT_FILENAME_3_FIGURES(FIGURES_3, SegmentExtension.VTT),
    VTT_SEGMENT_FILENAME_4_FIGURES(FIGURES_4, SegmentExtension.VTT),
    VTT_SEGMENT_FILENAME_5_FIGURES(FIGURES_5, SegmentExtension.VTT);

    public static final String KEY = "-hls_segment_filename";
    private final String value;
    private final SegmentExtension segmentExtension;

    HlsSegmentFilename(String value, SegmentExtension segmentExtension) {
        this.value = value;
        this.segmentExtension = segmentExtension;
    }

    public String getKey() {
        return KEY;
    }

    public String getValue() {
        return value + segmentExtension.getValue();
    }

}

