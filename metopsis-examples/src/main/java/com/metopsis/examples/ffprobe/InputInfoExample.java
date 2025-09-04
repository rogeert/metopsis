package com.metopsis.examples.ffprobe;

import com.metopsis.api.io.info.MediaInfo;
import com.metopsis.impl.command.ffprobe.SourceInfoCommand;
import com.metopsis.properties.config.factory.ConfigurableObjectFactory;
import com.metopsis.properties.mapped.VideoFiles;

public class InputInfoExample {
    public static void main(String[] args) {

        final VideoFiles videoFiles = ConfigurableObjectFactory.create(VideoFiles.class);

        final SourceInfoCommand sourceInfoCommand = SourceInfoCommand.builder()
                .inputFile(videoFiles.getLargeVideoFile().toAbsolutePath())
                .build();

        MediaInfo mediaInfo = sourceInfoCommand.execute();

        System.out.println(mediaInfo);
    }
}
