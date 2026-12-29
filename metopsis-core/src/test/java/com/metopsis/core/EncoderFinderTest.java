package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.metopsis.core.FakeTool.Behaviour;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** With another program in place of FFmpeg, so that no graphics card is needed. */
@Timeout(60)
class EncoderFinderTest {

    private static final GraphicsCards LINUX = new GraphicsCards("Linux", TestCards.NO_CARDS);
    private static final GraphicsCards WINDOWS = new GraphicsCards("Windows 11", TestCards.NO_CARDS);
    private static final GraphicsCards MAC = new GraphicsCards("Mac OS X", TestCards.NO_CARDS);

    private static final EncoderFinder WORKING = finder(Behaviour.EXIT, "0");
    private static final EncoderFinder FAILING = finder(Behaviour.PROBE_MISSING_FILE);

    private static EncoderFinder finder(Behaviour behaviour, String... arguments) {
        return new EncoderFinder(_ -> FakeTool.command(behaviour, arguments), EncoderFinder.LIMIT, LINUX);
    }

    @Test
    void encodesOnePictureWithTheSettingsThatARunWouldHave() {
        assertThat(EncoderFinder.trialOf(TestCards.nvidia(VideoCodec.H264)).arguments())
                .containsExactly(
                        "-hide_banner", "-nostats", "-loglevel", "level+info", "-progress", "pipe:1", "-n",
                        "-f", "lavfi", "-i", "color=black:s=640x360",
                        "-c:v", "h264_nvenc", "-rc", "vbr", "-cq", "23", "-b:v", "0", "-pix_fmt", "yuv420p",
                        "-frames:v", "1", "-f", "null", "-");
    }

    @Test
    void takesACardThatWorks() throws InterruptedException {
        VideoEncoder card = TestCards.nvidia(VideoCodec.H265);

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
                new EncoderFinder(_ -> FakeTool.command(Behaviour.IGNORE_Q), Duration.ofMillis(500), LINUX);

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> impatient.graphicsCard(VideoCodec.H264))
                .withMessageContaining("did not encode a picture");
        assertThat(impatient.graphicsCardOrProcessor(VideoCodec.H264).usesGraphicsCard()).isFalse();
    }

    @Test
    void startsNothingForCodecsThatNoCardMakes() throws InterruptedException {
        EncoderFinder unused = new EncoderFinder(_ -> {
            throw new AssertionError("nothing to try");
        }, EncoderFinder.LIMIT, LINUX);

        assertThat(unused.graphicsCardOrProcessor(VideoCodec.VP9)).isEqualTo(VideoEncoder.onProcessor(VideoCodec.VP9));
        assertThatIllegalArgumentException().isThrownBy(() -> unused.graphicsCard(VideoCodec.VP9))
                .withMessageContaining("H264, H265, AV1 on the graphics card, but not VP9");
    }

    @Test
    void knowsTheCardsOfEverySystem(@TempDir Path drivers) throws IOException {
        assertThat(LINUX.encodersFor(VideoCodec.H264)).containsExactly(TestCards.nvidia(VideoCodec.H264));
        assertThat(WINDOWS.encodersFor(VideoCodec.AV1))
                .containsExactly(TestCards.nvidia(VideoCodec.AV1), TestCards.amdOnWindows(VideoCodec.AV1));
        assertThat(MAC.encodersFor(VideoCodec.H265)).containsExactly(TestCards.apple(VideoCodec.H265));
        assertThat(MAC.encodersFor(VideoCodec.AV1)).isEmpty();

        String intel = "0x8086\n";
        String amd = "0x1002\n";
        for (Map.Entry<String, String> card : Map.of("renderD128", amd, "renderD129", intel, "card0", amd).entrySet()) {
            Path device = Files.createDirectories(drivers.resolve(card.getKey()).resolve("device"));
            Files.writeString(device.resolve("vendor"), card.getValue());
        }
        Files.createDirectory(drivers.resolve("renderD130"));
        assertThat(new GraphicsCards("Linux", drivers).encodersFor(VideoCodec.H264))
                .containsExactly(TestCards.nvidia(VideoCodec.H264), TestCards.amdOnLinux(VideoCodec.H264));
    }

    @Test
    void triesTheNextCardAndShowsTheFailureThatMatters() throws InterruptedException {
        assertThat(windowsWhere("Cannot load nvcuda.dll", null).graphicsCard(VideoCodec.H264))
                .isEqualTo(TestCards.amdOnWindows(VideoCodec.H264));

        String busy = "OpenEncodeSessionEx failed: out of memory (10): (no details)";
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> windowsWhere(busy, "DLL amfrt64.dll failed to open").graphicsCard(VideoCodec.H264))
                .withMessageContaining("takes no more encodes now")
                .satisfies(failure -> assertThat(failure.getSuppressed()).hasSize(1));
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> windowsWhere("Cannot load nvcuda.dll", "CreateComponent failed")
                        .graphicsCard(VideoCodec.H264))
                .withMessageContaining("CreateComponent failed");
    }

    /** Otherwise nobody would know why the slower card is used. */
    @Test
    void logsThatABetterCardFailed() {
        String log = CapturedLog.of(() -> assertThat(inOneGo(
                windowsWhere("OpenEncodeSessionEx failed: out of memory (10)", null), VideoCodec.H264))
                .isEqualTo(TestCards.amdOnWindows(VideoCodec.H264)));

        assertThat(log).contains("h264_amf encodes H264, because another graphics card failed",
                "takes no more encodes");
        assertThat(CapturedLog.of(() -> inOneGo(windowsWhere("Cannot load nvcuda.dll", null), VideoCodec.H264)))
                .isEmpty();
    }

    /** Older versions only warn that the option for key frames has no effect. */
    @Test
    void needsAnFFmpegThatCanPlaceKeyFramesOnAmdCards() {
        EncoderFinder old = new EncoderFinder(command -> command.arguments().contains("h264_amf")
                ? FakeTool.command(Behaviour.LOG_AND_EXIT, "0", "[warning] Codec AVOption forced_idr"
                        + " (Forcing I frames as IDR frames) has not been used for any stream.")
                : FakeTool.command(Behaviour.LOG_AND_EXIT, "1", "[error] Cannot load nvcuda.dll"),
                EncoderFinder.LIMIT, WINDOWS);

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> old.graphicsCard(VideoCodec.H264))
                .withMessageContaining("only since version 8.0");
    }

    @Test
    void saysWhatAppleChipsCannotEncode() throws InterruptedException {
        EncoderFinder onMac = new EncoderFinder(_ -> {
            throw new AssertionError("nothing to try");
        }, EncoderFinder.LIMIT, MAC);

        assertThat(onMac.graphicsCardOrProcessor(VideoCodec.AV1)).isEqualTo(VideoEncoder.onProcessor(VideoCodec.AV1));
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> onMac.graphicsCard(VideoCodec.AV1))
                .withMessageStartingWith("Apple's chips can't encode AV1.");
    }

    /** @param amd the error with that card; null if it works */
    private static EncoderFinder windowsWhere(String nvidia, String amd) {
        return new EncoderFinder(command -> {
            String error = command.arguments().contains("h264_amf") ? amd : nvidia;
            return error == null
                    ? FakeTool.command(Behaviour.EXIT, "0")
                    : FakeTool.command(Behaviour.LOG_AND_EXIT, "1", "[error] " + error);
        }, EncoderFinder.LIMIT, WINDOWS);
    }

    /** That is no answer about the card. */
    @Test
    void passesOnThatFFmpegCannotBeStarted() {
        EncoderFinder broken = new EncoderFinder(_ -> List.of(Path.of("no-such-ffmpeg").toString()),
                EncoderFinder.LIMIT, LINUX);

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
