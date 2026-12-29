package com.metopsis.core;

/**
 * Streams of one input that go into an output.
 *
 * @param input the position of the input, counted from 0
 * @param streams which of its streams, in FFmpeg's notation
 * @param areSubtitles whether it is certain that they are subtitles
 * @param optional whether the run goes on if there are none
 */
record StreamMap(int input, String streams, boolean areSubtitles, boolean optional) {

    private static final String SEPARATOR = ":";
    private static final String OPTIONAL = "?";

    StreamMap {
        Arguments.requireAtLeast(0, input, "The input position");
    }

    String argument() {
        return input + SEPARATOR + streams + (optional ? OPTIONAL : "");
    }
}
