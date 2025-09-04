package com.metopsis.impl.mapper.stream;

import com.metopsis.api.io.info.stream.Stream;
import com.metopsis.api.io.info.stream.enums.CodecType;
import com.metopsis.api.mapper.MetopsisMapper;
import com.metopsis.api.util.EnumUtils;
import lombok.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public abstract class StreamMapper<T extends Stream> implements MetopsisMapper<com.github.kokorin.jaffree.ffprobe.Stream, T> {

    protected T stream;

    protected StreamMapper(){
    }

    @Override
    public T map(@NonNull com.github.kokorin.jaffree.ffprobe.Stream stream) {
        this.stream.setCodecLongName(stream.getCodecLongName());
        this.stream.setCodecName(stream.getCodecName());
        this.stream.setIndex(stream.getIndex());
        this.stream.setCodecType(EnumUtils.fromValue(stream.getCodecType(), CodecType.class));

        return this.stream;
    }

    public static List<String> getTitleTags(@NonNull com.github.kokorin.jaffree.ffprobe.Stream stream) {

        final List<String> tags = new ArrayList<>();

        Optional.ofNullable(stream.getTag("title")).ifPresent(tags::add);
        Optional.ofNullable(stream.getTag("language")).ifPresent(tags::add);

        return tags;
    }
}
