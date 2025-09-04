package com.metopsis.impl.command.ffprobe;

import com.github.kokorin.jaffree.LogLevel;
import com.github.kokorin.jaffree.ffprobe.FFprobe;
import com.github.kokorin.jaffree.ffprobe.FFprobeResult;
import com.github.kokorin.jaffree.ffprobe.UrlInput;
import com.metopsis.api.command.AbstractICommand;
import com.metopsis.api.io.info.MediaInfo;
import com.metopsis.impl.mapper.MediaInputInfoMapper;
import lombok.experimental.SuperBuilder;

import java.util.Optional;


@SuperBuilder
public class SourceInfoCommand extends AbstractICommand<FFprobe, MediaInfo> {

    private static final MediaInputInfoMapper MAPPER = new MediaInputInfoMapper();

    @Override
    public FFprobe createCommand() {
        commandInstance = FFprobe.atPath()
                .setInput(UrlInput.fromUrl(inputFile.toAbsolutePath().toString()))
                .setLogLevel(LogLevel.QUIET)
                .setShowStreams(true)
                .setShowFormat(true)
                .setShowChapters(true);

        return commandInstance;
    }

    @Override
    public MediaInfo execute() {
        final FFprobeResult result = Optional.ofNullable(commandInstance)
                .orElse(createCommand())
                .execute();

        return MAPPER.map(result);
    }
}
