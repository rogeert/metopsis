package com.metopsis.api.io.info.stream;

import com.metopsis.api.io.info.stream.enums.ChannelLayout;
import com.metopsis.api.io.info.stream.enums.Language;
import com.metopsis.api.io.info.stream.enums.SampleFormat;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class AudioStream extends Stream {
    private int sampleRate;
    private int channels;
    private Language language;
    private ChannelLayout channelLayout;
    private SampleFormat sampleFormat;
}