package com.metopsis.api.io.info.stream;

import com.metopsis.api.io.info.stream.enums.CodecType;
import lombok.Data;

@Data
public abstract class Stream {
    private int index;
    private String codecName;
    private String codecLongName;
    private CodecType codecType;
}