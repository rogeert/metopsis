package com.metopsis.impl.mapper.stream;

import com.github.kokorin.jaffree.ffprobe.Stream;
import com.metopsis.api.io.info.stream.SubtitleStream;
import com.metopsis.api.io.info.stream.enums.Language;
import lombok.NonNull;

public class SubtitleStreamMapper extends StreamMapper<SubtitleStream> {
    public SubtitleStreamMapper() {
        super();
    }

    @Override
    public SubtitleStream map(@NonNull Stream stream){
        this.stream = new SubtitleStream();
        super.map(stream);

        this.stream.setEncoding(stream.getCodecName());
        this.stream.setLanguage(Language.fromMultipleValues(getTitleTags(stream)));

        return this.stream;
    }
}
