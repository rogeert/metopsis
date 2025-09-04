package com.metopsis.impl.mapper.stream;

import com.metopsis.api.io.info.stream.AudioStream;
import com.metopsis.api.io.info.stream.enums.ChannelLayout;
import com.metopsis.api.io.info.stream.enums.Language;
import com.metopsis.api.io.info.stream.enums.SampleFormat;
import com.metopsis.api.util.EnumUtils;
import lombok.NonNull;

public class AudioStreamMapper extends StreamMapper<AudioStream> {
    public AudioStreamMapper() {
        super();
    }


    @Override
    public AudioStream map(com.github.kokorin.jaffree.ffprobe.@NonNull Stream stream){
        this.stream = new AudioStream();
        super.map(stream);
        this.stream.setChannelLayout(EnumUtils.fromValue(stream.getChannelLayout(), ChannelLayout.class));
        this.stream.setChannels(stream.getChannels());
        this.stream.setSampleRate(stream.getSampleRate());
        this.stream.setSampleFormat(EnumUtils.fromValue(stream.getSampleFmt(), SampleFormat.class));
        this.stream.setLanguage(Language.fromMultipleValues(getTitleTags(stream)));
        return this.stream;
    }
}
