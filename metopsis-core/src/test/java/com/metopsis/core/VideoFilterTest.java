package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

class VideoFilterTest {

    private static final Path LOGO = Path.of("logo.png");

    @Test
    void writesWhatFFmpegTakes() {
        assertThat(VideoFilter.stretch(640, 360)).hasToString("scale=640:360,setsar=1");
        assertThat(VideoFilter.letterbox(640, 360)).hasToString("scale='max(2,2*trunc(min(640,360*dar)/2))'"
                + ":'max(2,2*trunc(min(360,640/dar)/2))',setsar=1,pad=640:360:-1:-1");
        assertThat(VideoFilter.crop(640, 360)).hasToString("crop=640:360");
        assertThat(VideoFilter.crop(640, 360, 0, 7)).hasToString("crop=640:360:0:7");
        assertThat(VideoFilter.turn(Rotation.NONE)).hasToString("null");
        assertThat(VideoFilter.turn(Rotation.CLOCKWISE_180)).hasToString("hflip,vflip");
        assertThat(VideoFilter.deinterlace()).hasToString("bwdif=mode=send_frame:deint=interlaced");
        assertThat(VideoFilter.denoise(FilterStrength.MEDIUM)).hasToString("hqdn3d=4");
        assertThat(VideoFilter.sharpen(FilterStrength.LIGHT)).hasToString("unsharp=luma_amount=0.5");
        assertThat(VideoFilter.brightness(-0.25)).hasToString("eq=brightness=-0.25");
        assertThat(VideoFilter.fadeOut(Duration.ofMillis(1500), Duration.ofSeconds(1)))
                .hasToString("fade=out:st=1.5:d=1");
        assertThat(VideoFilter.burnIn(Path.of("film.mkv"), 1)).hasToString("subtitles=filename=file\\\\:film.mkv:si=1");
    }

    @Test
    void keepsBracesInNames() {
        assertThat(VideoFilter.burnIn(Path.of("a{number}.srt")))
                .hasToString("subtitles=filename=file\\\\:a{number}.srt");
    }

    /** FFmpeg would leave it out. */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "Windows has no names that end with a space")
    void keepsSpacesAtTheEndOfNames() {
        assertThat(VideoFilter.burnIn(Path.of("a "))).hasToString("subtitles=filename=file\\\\:a\\\\\\ ");
    }

    @Test
    void comparesFilters() {
        assertThat(VideoFilter.mirror()).isEqualTo(VideoFilter.of("hflip")).hasSameHashCodeAs(VideoFilter.of("hflip"))
                .isNotEqualTo(VideoFilter.turn(Rotation.CLOCKWISE_180));
    }

    /** Two logos must not mix up their pictures. */
    @Test
    void givesEachLogoItsOwnNames() {
        VideoFilter logo = VideoFilter.logo(LOGO, Corner.TOP_LEFT, 5);
        String first = logo.after("");

        assertThat(first).isEqualTo("null[film0];movie=filename=file\\\\:logo.png[logo0];"
                + "[film0][logo0]overlay=x=5:y=5:format=auto");
        assertThat(logo.after(first)).startsWith(first + ",null[film" + first.length() + "];")
                .endsWith("[film" + first.length() + "][logo" + first.length() + "]overlay=x=5:y=5:format=auto");
    }

    @Test
    void convertsOnlyHdrFilms() {
        VideoStream hdr = Films.video(0, 1920, 1080, Rotation.NONE, Map.of("color_transfer", "smpte2084"));
        VideoStream usual = Films.video(0, 1920, 1080, Rotation.NONE, Map.of("color_transfer", "bt709"));

        assertThat(VideoFilter.hdrToSdr(hdr).toString()).startsWith("zscale=t=linear").endsWith("format=yuv420p");
        assertThat(VideoFilter.hdrToSdr(usual)).hasToString("null");
        for (String matrix : List.of("ictcp", "bt2020c")) {
            VideoStream other = Films.video(
                    0, 1920, 1080, Rotation.NONE, Map.of("color_transfer", "smpte2084", "color_space", matrix));
            assertThat(VideoFilter.hdrToSdr(other)).as(matrix).hasToString("null");
        }
    }

    @Test
    void refusesWhatCannotWork() {
        assertRefused(() -> VideoFilter.stretch(641, 360), "The width must be even");
        assertRefused(() -> VideoFilter.crop(640, 8), "The height must be at least 16");
        assertRefused(() -> VideoFilter.crop(640, 360, -1, 0), "from the left");
        assertRefused(() -> VideoFilter.turn(Rotation.OTHER), "quarter turns");
        assertRefused(() -> VideoFilter.contrast(2.1), "The contrast goes from 0.0 to 2.0");
        assertRefused(() -> VideoFilter.saturation(Double.NaN), "The saturation goes");
        assertRefused(() -> VideoFilter.fadeIn(Duration.ZERO), "length of the fade");
        assertRefused(() -> VideoFilter.fadeOut(Duration.ofSeconds(-1), Duration.ofSeconds(1)), "before the film");
        assertRefused(() -> VideoFilter.logo(LOGO, Corner.TOP_LEFT, -1), "from the edges");
        assertRefused(() -> VideoFilter.burnIn(LOGO, -1), "The track");
        assertRefused(() -> VideoFilter.of(" "), "The filter");
    }

    private static void assertRefused(ThrowingCallable call, String message) {
        assertThatIllegalArgumentException().isThrownBy(call).withMessageContaining(message);
    }
}
