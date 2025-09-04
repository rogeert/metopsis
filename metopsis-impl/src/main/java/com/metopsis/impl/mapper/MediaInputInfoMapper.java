package com.metopsis.impl.mapper;

import com.github.kokorin.jaffree.StreamType;
import com.github.kokorin.jaffree.ffprobe.FFprobeResult;
import com.github.kokorin.jaffree.ffprobe.Stream;
import com.metopsis.api.io.info.Chapter;
import com.metopsis.api.io.info.Format;
import com.metopsis.api.io.info.MediaInfo;
import com.metopsis.api.io.info.stream.AudioStream;
import com.metopsis.api.io.info.stream.SubtitleStream;
import com.metopsis.api.io.info.stream.VideoStream;
import com.metopsis.api.mapper.MetopsisMapper;
import com.metopsis.impl.mapper.chapter.ChapterMapper;
import com.metopsis.impl.mapper.format.FormatMapper;
import com.metopsis.impl.mapper.stream.StreamMapperFactory;
import lombok.NonNull;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class MediaInputInfoMapper implements MetopsisMapper<FFprobeResult, MediaInfo> {

    private final MediaInfo mediaInfo = new MediaInfo();

    //mappers
    private final FormatMapper formatMapper = new FormatMapper();
    private final ChapterMapper chapterMapper = new ChapterMapper();
    private final StreamMapperFactory streamMapperFactory = new StreamMapperFactory();

    @Override
    public MediaInfo map(@NonNull FFprobeResult input) {

        final List<Chapter> chapters = input.getChapters().stream()
                .map(chapterMapper::map)
                .toList();

        final Map<StreamType, List<Stream>> grouped = input.getStreams()
                .stream()
                .collect(Collectors.groupingBy(Stream::getCodecType));

        final List<AudioStream> audioStreams = grouped
                .getOrDefault(StreamType.AUDIO, List.of())
                .stream()
                .map(streamMapperFactory::toAudioStream)
                .toList();

        final List<SubtitleStream> subtitleStreams = grouped
                .getOrDefault(StreamType.SUBTITLE, List.of())
                .stream()
                .map(streamMapperFactory::toSubtitleStream)
                .toList();

        final VideoStream videoStream = grouped
                .getOrDefault(StreamType.VIDEO, List.of())
                .stream()
                .findFirst()
                .map(streamMapperFactory::toVideoStream)
                .orElse(null);

        final Format format = formatMapper.map(input.getFormat());

        mediaInfo.setChapters(chapters);
        mediaInfo.setAudioStreams(audioStreams);
        mediaInfo.setSubtitleStreams(subtitleStreams);
        mediaInfo.setVideoStream(videoStream);
        mediaInfo.setFormat(format);

        return mediaInfo;
    }
}
