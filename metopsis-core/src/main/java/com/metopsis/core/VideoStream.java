package com.metopsis.core;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.Set;

/**
 * A video stream. Cover art is one too: see {@link #isCoverArt()}.
 *
 * <p>A minor version may add components, so the constructor and record patterns can change; the accessors stay.
 *
 * @param width the width in pixels as stored, before rotation; 0 if unknown
 * @param height the height in pixels as stored, before rotation; 0 if unknown
 * @param rotation how a player must turn the picture
 * @param frameRate the average frames per second; empty if unknown, and for cover art
 * @param pixelFormatName FFmpeg's name for the pixel format, such as {@code yuv420p}
 * @param bitRate the bits per second; many formats don't store it
 */
public record VideoStream(
        int index,
        Optional<String> codecName,
        int width,
        int height,
        Rotation rotation,
        OptionalDouble frameRate,
        Optional<String> pixelFormatName,
        OptionalLong bitRate,
        Set<Disposition> dispositions,
        Map<String, String> tags,
        Map<String, String> properties)
        implements MediaStream {

    /** Copies the collections and checks that nothing is null. */
    public VideoStream {
        Objects.requireNonNull(codecName, "codecName");
        Objects.requireNonNull(rotation, "rotation");
        Objects.requireNonNull(frameRate, "frameRate");
        Objects.requireNonNull(pixelFormatName, "pixelFormatName");
        Objects.requireNonNull(bitRate, "bitRate");
        dispositions = Set.copyOf(dispositions);
        tags = Ordered.copyOf(tags);
        properties = Ordered.copyOf(properties);
    }

    /** Whether the video is in this codec. */
    public boolean hasCodec(VideoCodec codec) {
        return codecName.filter(codec.ffprobeName()::equals).isPresent();
    }

    /** Whether the pixels are stored in this format. */
    public boolean hasPixelFormat(PixelFormat format) {
        return pixelFormatName.filter(format.ffmpegName()::equals).isPresent();
    }

    /** Whether the film is in HDR10 or HLG, brighter than ordinary screens show. See {@link VideoFilter#hdrToSdr}. */
    public boolean isHdr() {
        return HdrFormat.of(this).isPresent();
    }

    /** Whether this is a picture that belongs to the file, not a video. */
    public boolean isCoverArt() {
        return dispositions.contains(Disposition.ATTACHED_PIC);
    }
}
