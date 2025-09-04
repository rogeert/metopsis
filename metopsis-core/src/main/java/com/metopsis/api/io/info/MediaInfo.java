package com.metopsis.api.io.info;

import com.metopsis.api.io.info.stream.AudioStream;
import com.metopsis.api.io.info.stream.SubtitleStream;
import com.metopsis.api.io.info.stream.VideoStream;
import lombok.Data;

import java.util.List;

@Data
public class MediaInfo {

    private Format format;
    private List<Chapter> chapters;
    private List<AudioStream> audioStreams;
    private List<SubtitleStream> subtitleStreams;
    private VideoStream videoStream;
}
