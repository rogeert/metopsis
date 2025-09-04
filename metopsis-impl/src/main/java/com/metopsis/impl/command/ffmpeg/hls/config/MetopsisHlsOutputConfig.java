package com.metopsis.impl.command.ffmpeg.hls.config;

import com.metopsis.impl.enums.SubtitleFormat;
import lombok.Builder;
import lombok.NonNull;

import java.nio.file.Path;

@Builder
public class MetopsisHlsOutputConfig implements HlsOutputConfig {

    @NonNull
    private final Path baseOutputPath;
    @Builder.Default
    private final String streamingBaseUrl = "http://localhost:8080/streaming/";// Default URL for streaming
    private final String encryptionKey;

    @Builder.Default
    private final SubtitleFormat subtitleFormat = SubtitleFormat.SINGLE;
    @Builder.Default
    private final String videoFolderName = "video";
    @Builder.Default
    private final String audioFolderName = "audio";
    @Builder.Default
    private final String subtitleFolderName = "sub";
    @Builder.Default
    private final String playlistName = "playlist.m3u8";
    @Builder.Default
    private final String streamingPlaylistName = "streaming.m3u8";
    @Builder.Default
    private final String masterPlaylistName = "master.m3u8";
    @Builder.Default
    private final String masterStreamingPlaylistName = "master_streaming.m3u8";


    @Override
    public Path baseOutputPath() {
        return baseOutputPath;
    }

    @Override
    public String streamingBaseUrl() {
        return streamingBaseUrl;
    }

    @Override
    public String encryptionSecret() {
        return encryptionKey;
    }

    @Override
    public SubtitleFormat subtitleFormat() {
        return subtitleFormat;
    }

    @Override
    public String videoFolderName() {
        return videoFolderName;
    }

    @Override
    public String audioFolderName() {
        return audioFolderName;
    }

    @Override
    public String subtitleFolderName() {
        return subtitleFolderName;
    }

    @Override
    public String playlistName() {
        return playlistName;
    }

    @Override
    public String streamingPlaylistName() {
        return streamingPlaylistName;
    }

    @Override
    public String masterPlaylistName() {
        return masterPlaylistName;
    }

    @Override
    public String masterStreamingPlaylistName() {
        return masterStreamingPlaylistName;
    }

}
