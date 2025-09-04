package com.metopsis.impl.command.argument;


import com.metopsis.api.command.argument.KeyValueArgument;

/**
 * Enumerates HLS playlist types for the -hls_playlist_type option.
 */
public enum HlsPlaylistType implements KeyValueArgument {
    EVENT("event"),
    VOD("vod");

    public static final String KEY = "-hls_playlist_type";
    public final String value;

    HlsPlaylistType(String value) {
        this.value = value;
    }

    @Override
    public String getKey() {
        return KEY;
    }

    @Override
    public String getValue() {
        return value;
    }
}
