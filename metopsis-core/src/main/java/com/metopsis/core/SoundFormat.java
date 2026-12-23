package com.metopsis.core;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;
import java.util.stream.Collectors;

/** The sound files that {@link Recipes} can make. The ending of the file decides. */
enum SoundFormat {
    M4A(".m4a", AudioCodec.AAC, 192),
    MP3(".mp3", AudioCodec.MP3, 192),
    OPUS(".opus", AudioCodec.OPUS, 128),
    FLAC(".flac", AudioCodec.FLAC),
    WAV(".wav", "pcm_s16le", "pcm_s16le", OptionalInt.empty());

    private static final int STEREO = 2;

    private final String ending;
    private final String encoder;
    private final String ffprobeName;
    private final OptionalInt kbps;

    SoundFormat(String ending, AudioCodec codec) {
        this(ending, codec.encoder(), codec.ffprobeName(), OptionalInt.empty());
    }

    SoundFormat(String ending, AudioCodec codec, int kbps) {
        this(ending, codec.encoder(), codec.ffprobeName(), OptionalInt.of(kbps));
    }

    SoundFormat(String ending, String encoder, String ffprobeName, OptionalInt kbps) {
        this.ending = ending;
        this.encoder = encoder;
        this.ffprobeName = ffprobeName;
        this.kbps = kbps;
    }

    /** @throws IllegalArgumentException if no sound file has this ending */
    static SoundFormat of(Path target) {
        return Arrays.stream(values())
                .filter(format -> FileEnding.is(format.ending, target))
                .findFirst()
                .orElseThrow(() -> FileEnding.unknown("a sound file", endings(), target));
    }

    static List<String> endings() {
        return Arrays.stream(values()).map(format -> format.ending).collect(Collectors.toList());
    }

    /** Whether this sound can go into the file as it is. */
    boolean canHold(AudioStream sound) {
        return sound.codecName().filter(ffprobeName::equals).isPresent();
    }

    /** Takes the sound as it is if that is possible, because it is faster and loses nothing. */
    Output put(AudioStream sound, Output output) {
        return canHold(sound) ? output.copyAudio() : encode(sound, output);
    }

    /** With at most two channels if something is lost anyway: not every encoder takes every layout of more. */
    Output encode(AudioStream sound, Output output) {
        Output encoded = output.audioEncoder(encoder);
        if (kbps.isEmpty()) {
            return encoded;
        }
        if (sound.channels() > STEREO) {
            encoded = encoded.audioChannels(STEREO);
        }
        if (this != M4A) {
            return encoded.audioKbps(kbps.getAsInt());
        }
        OptionalInt sampleRate = AacSettings.sampleRateFor(sound);
        if (sampleRate.isPresent()) {
            encoded = encoded.audioSampleRate(sampleRate.getAsInt());
        }
        return encoded.audioKbps(AacSettings.kbpsFor(Math.min(STEREO, sound.channels())));
    }
}
