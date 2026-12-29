package com.metopsis.cli.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.metopsis.cli.InstalledFFmpeg;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
import com.metopsis.core.FFmpegCommand;
import com.metopsis.core.VideoCodec;
import com.metopsis.core.VideoEncoder;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class JobCommandTest {

    private static final int FIXED = 7;
    private static final Path OUTPUT = Path.of("new.mp4");

    @Test
    void playsEverywhere() {
        assertThat(arguments(codecs(Picture.H264, Quality.NORMAL, PictureSize.ORIGINAL, Sound.AAC)))
                .containsExactly("-i", "file:old.mkv", "-c:v", "libx264", "-crf", "23", "-pix_fmt", "yuv420p",
                        "-c:a", "aac", "-ar", "48000", "-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2",
                        "-map", "0:V:0?", "-map", "0:a?",
                        "file:new.mp4");
    }

    @Test
    void makesSmallerFilesThatApplePlays() {
        assertThat(arguments(codecs(Picture.H265, Quality.NORMAL, PictureSize.ORIGINAL, Sound.OPUS)))
                .containsExactly("-i", "file:old.mkv", "-c:v", "libx265", "-tag:v", "hvc1", "-crf", "25", "-c:a",
                "libopus", "-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2", "-map", "0:V:0?",
                        "-map", "0:a?", "file:new.mp4");
    }

    /** With an encoder that every computer has, because only core can make one for the card. */
    @Test
    void takesTheEncoderThatItIsGiven() throws InterruptedException {
        VideoEncoder given = InstalledFFmpeg.orSkip().graphicsCardOrProcessor(VideoCodec.VP9);
        for (Picture picture : List.of(Picture.H264, Picture.H265)) {
            Settings.Codecs codecs = codecs(picture, Quality.NORMAL, PictureSize.ORIGINAL, Sound.NONE);
            assertThat(JobCommand.of("old.mkv", OUTPUT, codecs, Optional.empty(), Optional.of(given), false)
                    .arguments())
                    .containsSequence("-c:v", "libvpx-vp9");
        }
    }

    @Test
    void limitsTheShorterSideForPhones() {
        assertThat(arguments(codecs(Picture.H264, Quality.NORMAL, PictureSize.PHONE, Sound.AAC)))
                .contains("scale='if(gt(iw,ih),-2,trunc(min(720,iw)/2)*2)':'if(gt(iw,ih),trunc(min(720,ih)/2)*2,-2)'");
    }

    @Test
    void keepsOnlyTheSound() {
        assertThat(arguments(codecs(Picture.NONE, Quality.NORMAL, PictureSize.ORIGINAL, Sound.FLAC)))
                .containsExactly("-i", "file:old.mkv", "-c:a", "flac", "-map", "0:a?", "file:new.mp4");
    }

    @Test
    void copiesEverything() {
        assertThat(arguments(codecs(Picture.COPY, Quality.NORMAL, PictureSize.ORIGINAL, Sound.COPY)))
                .containsExactly("-i", "file:old.mkv", "-c:v", "copy", "-c:a", "copy", "-map", "0:V:0?",
                        "-map", "0:a?", "file:new.mp4");
    }

    @Test
    void everyQualityHasItsNumber() {
        assertThat(arguments(codecs(Picture.H264, Quality.HIGH, PictureSize.ORIGINAL, Sound.NONE))).contains("18");
        assertThat(arguments(codecs(Picture.H264, Quality.SMALL, PictureSize.ORIGINAL, Sound.NONE))).contains("28");
        assertThat(arguments(codecs(Picture.H265, Quality.HIGH, PictureSize.ORIGINAL, Sound.NONE))).contains("20");
        assertThat(arguments(codecs(Picture.H265, Quality.SMALL, PictureSize.ORIGINAL, Sound.NONE))).contains("30");
    }

    @Test
    void passesOptionsOnAsTheyAre() {
        assertThat(arguments(new Settings.Options(List.of("-vf", "scale=1280:-2", "-metadata", "title=a b"))))
                .containsExactly("-i", "file:old.mkv", "-vf", "scale=1280:-2", "-metadata", "title=a b",
                        "file:new.mp4");
    }

    /** Otherwise FFmpeg would write the parts of a DASH stream to the folder of the service on Windows. */
    @Test
    void writesFoldersWithSlashesOnEverySystem() {
        Settings.Options options = new Settings.Options(List.of("-c", "copy"));

        assertThat(JobCommand.of("old.mkv", Path.of("films", "new.mpd"), options, false).arguments()).last()
                .isEqualTo("file:films/new.mpd");
    }

    @Test
    void leavesAddressesAsTheyAre() {
        Settings.Options none = new Settings.Options(List.of());
        assertThat(JobCommand.of("https://example.com/a.m3u8", OUTPUT, none, false).arguments())
                .contains("https://example.com/a.m3u8");
    }

    @Test
    void onlyReplacesIfAsked() {
        Settings.Options none = new Settings.Options(List.of());
        assertThat(JobCommand.of("old.mkv", OUTPUT, none, false).arguments()).contains("-n").doesNotContain("-y");
        assertThat(JobCommand.of("old.mkv", OUTPUT, none, true).arguments()).contains("-y").doesNotContain("-n");
    }

    @Test
    void refusesOptionsThatMetopsisSetsItself() {
        assertThatIllegalArgumentException().isThrownBy(() -> arguments(new Settings.Options(List.of("-y"))));
    }

    private static List<String> arguments(Settings.Options options) {
        return withoutFixed(JobCommand.of("old.mkv", OUTPUT, options, false));
    }

    private static Settings.Codecs codecs(Picture picture, Quality quality, PictureSize size, Sound sound) {
        return new Settings.Codecs(picture, quality, size, sound);
    }

    private static List<String> arguments(Settings.Codecs codecs) {
        return withoutFixed(JobCommand.of("old.mkv", OUTPUT, codecs, Optional.empty(), Optional.empty(), false));
    }

    private static List<String> withoutFixed(FFmpegCommand command) {
        List<String> all = command.arguments();
        return all.subList(FIXED, all.size());
    }
}
