package com.metopsis.examples.ffprobe;

import com.github.kokorin.jaffree.ffprobe.FFprobeResult;
import com.metopsis.api.io.info.MediaInfo;
import com.metopsis.impl.command.ffprobe.FfprobeCommand;
import com.metopsis.impl.command.ffprobe.SourceInfoCommand;
import com.metopsis.impl.mapper.MediaInputInfoMapper;
import com.metopsis.properties.config.factory.ConfigurableObjectFactory;
import com.metopsis.properties.mapped.VideoFiles;

public class InputInfoExample {
    public static void main(String[] args) {

        final VideoFiles videoFiles = ConfigurableObjectFactory.create(VideoFiles.class);

        final FfprobeCommand sourceInfoCommand = SourceInfoCommand.builder()
                .input(videoFiles.getLargeVideoFile().toAbsolutePath().toString())
                .build();
        final FFprobeResult result = sourceInfoCommand.execute();

        final MediaInputInfoMapper mediaInputInfoMapper = new MediaInputInfoMapper();

        MediaInfo mediaInfo = mediaInputInfoMapper.map(result);

        System.out.println(mediaInfo);
    }
}
