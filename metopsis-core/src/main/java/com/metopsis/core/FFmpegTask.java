package com.metopsis.core;

/** What FFmpeg can run: a command, or an HLS package. */
public sealed interface FFmpegTask permits FFmpegCommand, HlsPackage {}
