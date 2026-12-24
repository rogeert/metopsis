package com.metopsis.core;

import java.nio.file.Path;

/** Encoders of graphics cards that this computer doesn't need to have. */
final class TestCards {

    static final String AMD_CARD = "/dev/dri/renderD128";

    /** So that no card of this computer is found. */
    static final Path NO_CARDS = Path.of("no-such-folder");

    private TestCards() {}

    static VideoEncoder nvidia(VideoCodec codec) {
        return VideoEncoder.onGraphicsCard(codec, NvidiaEncoder.of(codec).orElseThrow());
    }

    static VideoEncoder apple(VideoCodec codec) {
        return VideoEncoder.onGraphicsCard(codec, AppleEncoder.of(codec).orElseThrow());
    }

    static VideoEncoder amdOnWindows(VideoCodec codec) {
        return VideoEncoder.onGraphicsCard(codec, AmdWindowsEncoder.of(codec).orElseThrow());
    }

    static VideoEncoder amdOnLinux(VideoCodec codec) {
        return VideoEncoder.onGraphicsCard(codec, AmdLinuxEncoder.of(codec, AMD_CARD).orElseThrow());
    }
}
