package com.metopsis.impl.mapper.chapter;

import com.metopsis.api.io.info.Chapter;
import com.metopsis.api.mapper.MetopsisMapper;
import lombok.NonNull;

public class ChapterMapper implements MetopsisMapper<com.github.kokorin.jaffree.ffprobe.Chapter, Chapter> {

    @Override
    public Chapter map(@NonNull com.github.kokorin.jaffree.ffprobe.Chapter input) {

        final Chapter chapter = new Chapter();

        chapter.setId(input.getId());
        chapter.setStart(input.getStart());
        chapter.setEnd(input.getEnd());
        chapter.setTitle(input.getTag("title"));

        return chapter;
    }
}
