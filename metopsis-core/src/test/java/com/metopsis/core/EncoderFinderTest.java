package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.metopsis.core.FakeTool.Behaviour;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** With another program in place of FFmpeg, so that no graphics card is needed. */
@Timeout(60)
class EncoderFinderTest {

    private static final EncoderFinder WORKING = finder(Behaviour.EXIT, "0");
    private static final EncoderFinder FAILING = finder(Behaviour.PROBE_MISSING_FILE);

    private static EncoderFinder finder(Behaviour behaviour, String... arguments) {
        return new EncoderFinder(_ -> FakeTool.command(behaviour, arguments), EncoderFinder.LIMIT);
    }

    @Test
    void encodesOnePictureWithTheSettingsThatARunWouldHave() {
        assertThat(EncoderFinder.trialOf(VideoEncoder.onGraphicsCard(VideoCodec.H264)).arguments())
                .containsExactly(
                        "-hide_banner", "-nostats", "-loglevel", "level+warning", "-progress", "pipe:1", "-n",
                        "-f", "lavfi", "-i", "color=black:s=256x256",
                        "-c:v", "h264_nvenc", "-rc", "vbr", "-cq", "23", "-b:v", "0", "-pix_fmt", "yuv420p",
                        "-frames:v", "1", "-f", "null", "-");
    }

    @Test
    void takesACardThatWorks() throws InterruptedException {
        VideoEncoder card = VideoEncoder.onGraphicsCard(VideoCodec.H265);

        assertThat(WORKING.graphicsCard(VideoCodec.H265)).isEqualTo(card);
        assertThat(WORKING.graphicsCardOrProcessor(VideoCodec.H265)).isEqualTo(card);
    }

    @Test
    void takesTheProcessorWithoutACardAndLogsWhy() {
        String log = CapturedLog.of(() -> assertThat(inOneGo(FAILING, VideoCodec.H264))
                .isEqualTo(VideoEncoder.onProcessor(VideoCodec.H264)));

        assertThat(log).contains("The processor encodes H264", "No such file or directory");
    }

    private static VideoEncoder inOneGo(EncoderFinder finder, VideoCodec codec) {
        try {
            return finder.graphicsCardOrProcessor(codec);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void saysWhyADemandedCardCannotBeUsed() {
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> FAILING.graphicsCard(VideoCodec.AV1))
                .withMessageStartingWith("No graphics card can encode AV1 now.\n  file:none.mkv: No such file")
                .withMessageContaining("graphicsCardOrProcessor(...)")
                .satisfies(failure -> assertThat(failure.exitCode()).hasValue(1));
    }

    @Test
    void doesNotWaitForACardThatHangs() throws InterruptedException {
        EncoderFinder impatient =
                new EncoderFinder(_ -> FakeTool.command(Behaviour.IGNORE_Q), Duration.ofMillis(500));

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> impatient.graphicsCard(VideoCodec.H264))
                .withMessageContaining("did not encode a picture");
        assertThat(impatient.graphicsCardOrProcessor(VideoCodec.H264).usesGraphicsCard()).isFalse();
    }

    @Test
    void startsNothingForCodecsThatNoCardMakes() throws InterruptedException {
        EncoderFinder unused = new EncoderFinder(_ -> {
            throw new AssertionError("nothing to try");
        }, EncoderFinder.LIMIT);

        assertThat(unused.graphicsCardOrProcessor(VideoCodec.VP9)).isEqualTo(VideoEncoder.onProcessor(VideoCodec.VP9));
        assertThatIllegalArgumentException().isThrownBy(() -> unused.graphicsCard(VideoCodec.VP9));
    }

    /** That is no answer about the card. */
    @Test
    void passesOnThatFFmpegCannotBeStarted() {
        EncoderFinder broken = new EncoderFinder(_ -> List.of(Path.of("no-such-ffmpeg").toString()), EncoderFinder.LIMIT);

        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(() -> broken.graphicsCardOrProcessor(VideoCodec.H264));
    }

    @Test
    void passesOnAnInterrupt() throws InterruptedException {
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        Thread thread = Thread.ofPlatform().start(() -> {
            Thread.currentThread().interrupt();
            try {
                finder(Behaviour.IGNORE_Q).graphicsCardOrProcessor(VideoCodec.H264);
            } catch (InterruptedException e) {
                thrown.set(e);
            }
        });
        thread.join();

        assertThat(thread.isAlive()).isFalse();
        assertThat(thrown.get()).isInstanceOf(InterruptedException.class);
    }
}
