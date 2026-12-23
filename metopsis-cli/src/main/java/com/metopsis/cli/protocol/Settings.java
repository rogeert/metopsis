package com.metopsis.cli.protocol;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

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

    /** Whether this is one of the recipes of core. Metopsis must look at their inputs before it can start them. */
    default boolean isRecipe() {
        return false;
    }

    /** Whether subtitles are left out although the format could have them. */
    default boolean losesSubtitles() {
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

    /** Only the sound. The ending of the output decides the format. */
    record Audio() implements Settings {

        @Override
        public boolean isRecipe() {
            return true;
        }
    }

    /**
     * One picture of a film.
     *
     * @param at its time in the film; empty for a tenth of the length
     * @param maxWidth empty for the width of the film
     */
    record OnePicture(Optional<Duration> at, Optional<Long> maxWidth) implements Settings {

        /** Checks that the time isn't negative and the width is possible. */
        public OnePicture {
            Objects.requireNonNull(at, "at");
            if (at.filter(Duration::isNegative).isPresent()) {
                throw new IllegalArgumentException("The time of a picture can't be negative.");
            }
            checkWidth(maxWidth);
        }

        @Override
        public boolean isRecipe() {
            return true;
        }
    }

    /**
     * Several pictures, spread over a film. Their files have the name of the output with a number.
     *
     * @param maxWidth empty for the width of the film
     */
    record Pictures(int count, Optional<Long> maxWidth) implements Settings {

        /** Checks that there are some and the width is possible. */
        public Pictures {
            if (count < 1) {
                throw new IllegalArgumentException("At least one picture is needed.");
            }
            checkWidth(maxWidth);
        }

        @Override
        public boolean isRecipe() {
            return true;
        }
    }

    /**
     * A part of a film or a sound file.
     *
     * @param to empty for the end
     */
    record Trim(Duration from, Optional<Duration> to, Cut cut, EncodeOn encodeOn) implements Settings {

        /** Checks that the times are in order, and that a graphics card has work. */
        public Trim {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            Objects.requireNonNull(cut, "cut");
            Objects.requireNonNull(encodeOn, "encodeOn");
            if (from.isNegative()) {
                throw new IllegalArgumentException("The start can't be negative.");
            }
            if (to.filter(end -> end.compareTo(from) <= 0).isPresent()) {
                throw new IllegalArgumentException("The end must be after the start.");
            }
            if (encodeOn == EncodeOn.GRAPHICS_CARD && cut == Cut.FAST) {
                throw new IllegalArgumentException("A fast cut encodes nothing, so a graphics card can't help.");
            }
        }

        @Override
        public boolean isRecipe() {
            return true;
        }

        @Override
        public boolean losesSubtitles() {
            return true;
        }

        @Override
        public boolean canUseGraphicsCard() {
            return cut == Cut.EXACT;
        }

        @Override
        public Settings on(EncodeOn other) {
            return canUseGraphicsCard() ? new Trim(from, to, cut, other) : this;
        }
    }

    /** Several films in one, in the order of the inputs. */
    record Join(EncodeOn encodeOn) implements Settings {

        /** Checks that it isn't null. */
        public Join {
            Objects.requireNonNull(encodeOn, "encodeOn");
        }

        @Override
        public boolean isRecipe() {
            return true;
        }

        @Override
        public boolean losesSubtitles() {
            return true;
        }

        @Override
        public boolean canUseGraphicsCard() {
            return true;
        }

        @Override
        public Settings on(EncodeOn other) {
            return new Join(other);
        }
    }

    private static void checkWidth(Optional<Long> maxWidth) {
        if (maxWidth.filter(width -> width < 1 || width > Integer.MAX_VALUE).isPresent()) {
            throw new IllegalArgumentException("A picture can't have this width: " + maxWidth.get());
        }
    }
}
