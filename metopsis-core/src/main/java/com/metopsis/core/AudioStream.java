package com.metopsis.core;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

/**
 * An audio stream.
 *
 * <p>A minor version may add components, so the constructor and record patterns can change; the accessors stay.
 *
 * @param sampleRate the samples per second; 0 if unknown
 * @param channels the number of channels; 0 if unknown
 * @param channelLayout FFmpeg's name for the layout, such as {@code stereo} or {@code 5.1}
 * @param bitRate the bits per second; many formats don't store it
 */
public record AudioStream(
        int index,
        Optional<String> codecName,
        int sampleRate,
        int channels,
        Optional<String> channelLayout,
        OptionalLong bitRate,
        Set<Disposition> dispositions,
        Map<String, String> tags,
        Map<String, String> properties)
        implements MediaStream {

    /** Copies the collections and checks that nothing is null. */
    public AudioStream {
        Objects.requireNonNull(codecName, "codecName");
        Objects.requireNonNull(channelLayout, "channelLayout");
        Objects.requireNonNull(bitRate, "bitRate");
        dispositions = Set.copyOf(dispositions);
        tags = Ordered.copyOf(tags);
        properties = Ordered.copyOf(properties);
    }

    /** Whether the audio is in this codec. */
    public boolean hasCodec(AudioCodec codec) {
        return codecName.filter(codec.ffprobeName()::equals).isPresent();
    }
}
