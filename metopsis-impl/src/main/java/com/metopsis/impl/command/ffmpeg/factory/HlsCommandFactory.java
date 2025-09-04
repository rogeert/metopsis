package com.metopsis.impl.command.ffmpeg.factory;

import com.metopsis.impl.command.ffmpeg.hls.audio.HlsAudioCommand;
import com.metopsis.impl.command.ffmpeg.hls.subtitle.HlsSubtitleCommand;
import com.metopsis.impl.command.ffmpeg.hls.video.HlsVideoCommand;

public interface HlsCommandFactory {

    HlsAudioCommand createAudioCommand();

    HlsVideoCommand createVideoCommand();

    HlsSubtitleCommand createSubtitleCommand();

}
