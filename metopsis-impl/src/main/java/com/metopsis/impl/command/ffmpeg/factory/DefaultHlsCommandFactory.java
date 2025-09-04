package com.metopsis.impl.command.ffmpeg.factory;

import com.metopsis.impl.command.ffmpeg.hls.audio.HlsAudioCommand;
import com.metopsis.impl.command.ffmpeg.hls.config.HlsOutputConfig;
import com.metopsis.impl.command.ffmpeg.hls.subtitle.HlsSubtitleCommand;
import com.metopsis.impl.command.ffmpeg.hls.video.HlsVideoCommand;
import lombok.RequiredArgsConstructor;


@RequiredArgsConstructor
public class DefaultHlsCommandFactory implements HlsCommandFactory {

    private final HlsOutputConfig hlsOutputConfig;

    @Override
    public HlsAudioCommand createAudioCommand() {
        return null;
    }

    @Override
    public HlsVideoCommand createVideoCommand() {
        return null;
    }

    @Override
    public HlsSubtitleCommand createSubtitleCommand() {
        return null;
    }
}
