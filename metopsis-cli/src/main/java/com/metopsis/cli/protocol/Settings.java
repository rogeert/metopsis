package com.metopsis.cli.protocol;

import java.util.List;
import java.util.Objects;

/** How a job makes its file or folder. */
public sealed interface Settings {

    /** What encodes the picture. The processor, if nothing is encoded or FFmpeg's own options say it. */
    default EncodeOn encodeOn() {
        return EncodeOn.PROCESSOR;
    }

    /** Whether the graphics card can be chosen for this. */
    default boolean canUseGraphicsCard() {
        return false;
    }

    /** The same, encoded there. Unchanged if there is nothing to choose. */
    default Settings on(EncodeOn encodeOn) {
        return this;
    }

    /** Choices that Metopsis turns into FFmpeg options. */
    record Codecs(Picture picture, Quality quality, PictureSize size, Sound sound, EncodeOn encodeOn)
            implements Settings {

        /** Checks that nothing is null, that something is left of the input, and that a graphics card has work. */
        public Codecs {
            Objects.requireNonNull(picture, "picture");
            Objects.requireNonNull(quality, "quality");
            Objects.requireNonNull(size, "size");
            Objects.requireNonNull(sound, "sound");
            Objects.requireNonNull(encodeOn, "encodeOn");
            if (picture == Picture.NONE && sound == Sound.NONE) {
                throw new IllegalArgumentException("Without picture and sound, nothing is left. Keep one of them.");
            }
            if (encodeOn == EncodeOn.GRAPHICS_CARD && !picture.isEncoded()) {
                throw new IllegalArgumentException("A graphics card can only encode H.264 and H.265.");
            }
        }

        /** On the processor. */
        public Codecs(Picture picture, Quality quality, PictureSize size, Sound sound) {
            this(picture, quality, size, sound, EncodeOn.PROCESSOR);
        }

        @Override
        public boolean canUseGraphicsCard() {
            return picture.isEncoded();
        }

        @Override
        public Settings on(EncodeOn other) {
            return canUseGraphicsCard() ? new Codecs(picture, quality, size, sound, other) : this;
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
    record Streaming(EncodeOn encodeOn) implements Settings {

        /** Checks that it isn't null. */
        public Streaming {
            Objects.requireNonNull(encodeOn, "encodeOn");
        }

        /** On the processor. */
        public Streaming() {
            this(EncodeOn.PROCESSOR);
        }

        @Override
        public boolean canUseGraphicsCard() {
            return true;
        }

        @Override
        public Settings on(EncodeOn other) {
            return new Streaming(other);
        }
    }
}
