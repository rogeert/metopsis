package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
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

    @Test
    void explainsANameThatFFmpegTakesForASeries() {
        assertThat(FailureAdvice.message("FFmpeg failed.", List.of(
                        "[image2 @ 0x1] Could find no file with path 'file:a%03d.png' and index in the range 0-4",
                        "Error opening input: No such file or directory")))
                .startsWith("FFmpeg takes the name of this picture for a numbered series: a%03d.png\n")
                .contains("no % in its name.");
    }

    @Test
    void explainsAnFFmpegThatCannotConvertHdr() {
        assertThat(FailureAdvice.message(
                        "FFmpeg failed.", List.of("No such filter: 'zscale'", "Error opening output file a.mp4.")))
                .startsWith("This FFmpeg can't convert the colours of HDR films: it has no filter called zscale.\n")
                .contains("built with zimg");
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

    /** FFmpeg 9.1 ends many failures with the same line. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "[libx264] width not divisible by 2 (321x181);Generic error in an external library|The encoder can't"
                        + " work",
                "Error opening output file: No such file or directory|Check that the file and its folder exist",
                "Error while opening encoder - maybe incorrect parameters;Could not open encoder before EOF|Nothing is"
                        + " there at the wanted time",
                "Non full-range YUV is non-standard, set strict_std_compliance to at most unofficial to use it.;Error"
                        + " while opening encoder - maybe incorrect parameters|Nothing is there at the wanted time"
            })
    void findsTheCauseBeforeThatNothingWasWritten(String errors, String advice) {
        List<String> all = Stream.concat(Stream.of(errors.split(";")), Stream.of(
                "Nothing was written into output file, because at least one of its streams received no packets."))
                        .toList();

        assertThat(FailureAdvice.message("FFmpeg failed.", all)).contains(advice);
    }

    /** The wanted time has nothing to do with it, and the consequences would hide the cause. */
    @Test
    void showsTheCauseWithoutItsConsequences() {
        assertThat(FailureAdvice.message("FFmpeg failed.", List.of(
                        "opus only supported in MP4.",
                        "Could not write header (incorrect codec parameters ?): Invalid argument",
                        "Error sending frames to consumers: Invalid argument",
                        "Task finished with error: Invalid argument",
                        "Terminating thread with error: Invalid argument",
                        "Nothing was written into output file, because at least one of its streams received no"
                                + " packets.")))
                .isEqualTo("""
                        FFmpeg failed.
                          opus only supported in MP4.
                          Could not write header (incorrect codec parameters ?): Invalid argument
                        All logged errors and the full command line are in this exception.""");
    }

    /** The card logs the second line for almost every failure. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "OpenEncodeSessionEx failed: incompatible client key (21): (no details)|takes no more encodes now",
                "InitializeEncoder failed: invalid param (8): Frame Dimension less than the minimum supported"
                        + " value.|small",
                "InitializeEncoder failed: Frame dimensions are less than the minimum supported value.|small",
                "Some other reason|only 8 bits: call pixelFormat(YUV420P)"
            })
    void advisesAboutTheGraphicsCard(String error, String advice) {
        assertThat(FailureAdvice.message("FFmpeg failed.", List.of(error, "No capable devices found")))
                .contains(error, advice);
    }

    /** What FFmpeg 9.1 logs if a card can't be opened. */
    private static List<String> cardErrors(String cause) {
        return List.of(
                cause,
                "Error while opening encoder - maybe incorrect parameters such as bit_rate, rate, width or height.",
                "Error sending frames to consumers: Unknown error occurred",
                "Task finished with error: Unknown error occurred",
                "Terminating thread with error: Unknown error occurred",
                "Could not open encoder before EOF",
                "Task finished with error: Invalid argument",
                "Terminating thread with error: Invalid argument",
                "Nothing was written into output file, because at least one of its streams received no packets.");
    }

    @Test
    void showsTheCauseAlthoughManyErrorsFollowIt() {
        String noCard = "cuInit(0) failed -> CUDA_ERROR_NO_DEVICE: no CUDA-capable device is detected";
        assertThat(FailureAdvice.messageOfTrial(VideoCodec.H264, cardErrors(noCard)))
                .startsWith("No graphics card can encode H264 now.\n  " + noCard)
                .endsWith("Update the driver, or use graphicsCardOrProcessor(...).");

        assertThat(FailureAdvice.message("FFmpeg failed.", cardErrors("No capable devices found")))
                .startsWith("FFmpeg failed.\n  No capable devices found")
                .contains("pixelFormat(YUV420P)");
    }

    @Test
    void explainsATrialThatFailedForAnotherReason() {
        assertThat(FailureAdvice.messageOfTrial(VideoCodec.H264, cardErrors(
                        "OpenEncodeSessionEx failed: incompatible client key (21): (no details)")))
                .contains("takes no more encodes now").doesNotContain("Update the driver");
        assertThat(FailureAdvice.messageOfTrial(VideoCodec.H264, cardErrors(
                        "OpenEncodeSessionEx failed: unsupported device (2): (no details)")))
                .startsWith("No graphics card can encode H264 now.\n  OpenEncodeSessionEx failed: unsupported device");
        assertThat(FailureAdvice.messageOfTrial(VideoCodec.H264, List.of("Unknown encoder 'h264_nvenc'")))
                .startsWith("This FFmpeg has no encoder called h264_nvenc.");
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
