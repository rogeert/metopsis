package com.metopsis.cli.protocol;

import java.util.List;
import java.util.Objects;

/** How a job makes its file or folder. */
public sealed interface Settings {

    /** Choices that Metopsis turns into FFmpeg options. */
    record Codecs(Picture picture, Quality quality, PictureSize size, Sound sound) implements Settings {

        /** Checks that nothing is null and that something is left of the input. */
        public Codecs {
            Objects.requireNonNull(picture, "picture");
            Objects.requireNonNull(quality, "quality");
            Objects.requireNonNull(size, "size");
            Objects.requireNonNull(sound, "sound");
            if (picture == Picture.NONE && sound == Sound.NONE) {
                throw new IllegalArgumentException("Without picture and sound, nothing is left. Keep one of them.");
            }
        }
    }

    /** FFmpeg's own options between input and output, one element for each argument. */
    record Options(List<String> arguments) implements Settings {

        /** Copies the list. */
        public Options {
            arguments = List.copyOf(arguments);
        }
    }

    /** A folder for streaming (HLS), with the film in several sizes. Subtitles that it can't have are left out. */
    record Streaming() implements Settings {}
}
