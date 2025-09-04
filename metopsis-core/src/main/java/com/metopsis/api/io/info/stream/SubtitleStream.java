package com.metopsis.api.io.info.stream;

import com.metopsis.api.io.info.stream.enums.Language;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class SubtitleStream extends Stream {
    private Language language;
    private String encoding;
}
