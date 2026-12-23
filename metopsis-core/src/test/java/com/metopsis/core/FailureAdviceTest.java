package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The errors were written by FFmpeg 9.1. */
class FailureAdviceTest {

    @Test
    void showsWhatFailedTheErrorsAndTheAdvice() {
        assertThat(FailureAdvice.message(
                        "FFmpeg failed with exit code 254.",
                        List.of(
                                "Error opening input: No such file or directory",
                                "Error opening input file file:nope.mkv.")))
                .isEqualTo("""
                        FFmpeg failed with exit code 254.
                          Error opening input: No such file or directory
                          Error opening input file file:nope.mkv.
                        Check that the file and its folder exist. A relative path starts at the folder the program \
                        runs in.""");
    }

    @Test
    void explainsAMissingEncoder() {
        assertThat(FailureAdvice.message(
                        "FFmpeg failed.", List.of("Unknown encoder 'libsvtav1'", "Error selecting an encoder")))
                .startsWith("This FFmpeg has no encoder called libsvtav1.\nChoose another codec");
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "Stream map '' matches no streams.|mapIfPresent",
                "Unable to choose an output format for 'o5.xyz'; use a standard extension|container(...)",
                "file:font.ttf: Invalid data found when processing input|not a media file",
                "file:.: Permission denied|not a folder",
                "Unrecognized option 'nooption'.|full command line"
            })
    void advises(String error, String advice) {
        assertThat(FailureAdvice.message("FFmpeg failed.", List.of(error)))
                .startsWith("FFmpeg failed.\n  " + error)
                .contains(advice);
    }

    /** The card logs the second line for almost every failure. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "OpenEncodeSessionEx failed: incompatible client key (21): (no details)|takes no more encodes now",
                "InitializeEncoder failed: invalid param (8): Frame Dimension less than the minimum supported value.|small",
                "Some other reason|only 8 bits: call pixelFormat(YUV420P)"
            })
    void advisesAboutTheGraphicsCard(String error, String advice) {
        assertThat(FailureAdvice.message("FFmpeg failed.", List.of(error, "No capable devices found")))
                .contains(error, advice);
    }

    @Test
    void showsOnlyTheLastErrors() {
        List<String> errors = IntStream.rangeClosed(1, 9).mapToObj(i -> "error " + i).toList();

        assertThat(FailureAdvice.message("FFmpeg failed.", errors))
                .contains("error 5", "error 9")
                .doesNotContain("error 4");
    }

    @Test
    void worksWithoutErrors() {
        assertThat(FailureAdvice.message("FFmpeg failed.", List.of())).startsWith("FFmpeg failed.\nAll logged errors");
    }
}
