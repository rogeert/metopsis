package com.metopsis.impl.mapper.stream;

import com.github.kokorin.jaffree.ffprobe.Stream;
import com.metopsis.api.io.info.stream.AudioStream;
import com.metopsis.api.io.info.stream.SubtitleStream;
import com.metopsis.api.io.info.stream.VideoStream;

public class StreamMapperFactory {

    private final StreamMapper<AudioStream> audioStreamMapper = new AudioStreamMapper();
    private final StreamMapper<VideoStream> videoStreamMapper = new VideoStreamMapper();
    private final StreamMapper<SubtitleStream> subtitleStreamStreamMapper = new SubtitleStreamMapper();

    public AudioStream toAudioStream(Stream stream){
        return audioStreamMapper.map(stream);
    }

    public VideoStream toVideoStream(Stream stream){
        return videoStreamMapper.map(stream);
    }

    public SubtitleStream toSubtitleStream(Stream stream){
        return subtitleStreamStreamMapper.map(stream);
    }

}
