package com.metopsis.impl.mapper.format;

import com.metopsis.api.io.info.Format;
import com.metopsis.api.mapper.MetopsisMapper;
import lombok.NonNull;

import java.nio.file.Path;

public class FormatMapper implements MetopsisMapper<com.github.kokorin.jaffree.ffprobe.Format, Format> {


    @Override
    public Format map(@NonNull com.github.kokorin.jaffree.ffprobe.Format input) {
        final Format format = new Format();

        format.setFilename(Path.of(input.getFilename()));
        format.setFormatName(input.getFormatName());
        format.setSize(input.getSize());
        format.setFormatLongName(input.getFormatLongName());
        format.setDuration(input.getDuration());

        return format;
    }
}
