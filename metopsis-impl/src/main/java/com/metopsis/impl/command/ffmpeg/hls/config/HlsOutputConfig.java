package com.metopsis.impl.command.ffmpeg.hls.config;


import com.metopsis.impl.enums.SubtitleFormat;

import java.nio.file.Path;

public interface HlsOutputConfig {


    Path baseOutputPath();

    String streamingBaseUrl();

    String encryptionSecret();

    SubtitleFormat subtitleFormat();

    String videoFolderName();

    String audioFolderName();

    String subtitleFolderName();

    String playlistName();

    String streamingPlaylistName();

    String masterPlaylistName();

    String masterStreamingPlaylistName();

}
