package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(60)
class ProbeIntegrationTest {

    private static FFmpeg ffmpeg;

    @TempDir
    private static Path folder;

    @BeforeAll
    static void makeMovie() throws IOException, InterruptedException {
        ffmpeg = InstalledFFmpeg.get();
        Files.writeString(folder.resolve("text.srt"), "1\n00:00:00,000 --> 00:00:01,000\nHällo\n");
        Files.writeString(folder.resolve("chapters.txt"), """
                ;FFMETADATA1
                title=Tëst
                [CHAPTER]
                TIMEBASE=1/1000
                START=0
                END=500
                title=Intro
                [CHAPTER]
                TIMEBASE=1/1000
                START=500
                END=1000
                """);
        InstalledFFmpeg.generate(
                folder,
                "-f", "lavfi", "-i", "testsrc2=size=128x72:rate=25:duration=1",
                "-f", "lavfi", "-i", "sine=duration=1",
                "-i", "text.srt", "-i", "chapters.txt",
                "-map", "0", "-map", "1", "-map", "2", "-map_metadata", "3", "-map_chapters", "3",
                "-c:v", "mpeg2video", "-c:a", "flac", "-ac", "2", "-c:s", "srt",
                "-metadata:s:a:0", "language=ger", "movie.mkv");
    }

    @Test
    void readsARealFile() throws InterruptedException {
        MediaInfo movie = ffmpeg.probe(folder.resolve("movie.mkv"));

        assertThat(movie.mayBe(Container.MATROSKA)).isTrue();
        assertThat(movie.duration().orElseThrow()).isCloseTo(Duration.ofSeconds(1), Duration.ofMillis(100));
        assertThat(movie.tags()).containsEntry("title", "Tëst");
        assertThat(movie.chapters()).extracting(chapter -> chapter.title().orElse("")).containsExactly("Intro", "");
        VideoStream video = movie.videoStreams().getFirst();
        assertThat(video.hasCodec(VideoCodec.MPEG2)).isTrue();
        assertThat(video.width()).isEqualTo(128);
        assertThat(video.height()).isEqualTo(72);
        assertThat(video.frameRate().orElseThrow()).isCloseTo(25, within(0.01));
        AudioStream audio = movie.audioStreams().getFirst();
        assertThat(audio.hasCodec(AudioCodec.FLAC)).isTrue();
        assertThat(audio.channels()).isEqualTo(2);
        assertThat(audio.language()).contains("ger");
        assertThat(movie.subtitleStreams().getFirst().hasCodec(SubtitleCodec.SUBRIP)).isTrue();
    }

    @Test
    void readsFilesWithDifficultNames() throws IOException, InterruptedException {
        TestSystem.requireNamesWithAnyLetters();
        for (String name : new String[] {"-dash.mkv", "with space & more.mkv", "ünï ☃.mkv", "100%.mkv"}) {
            Path file = Files.copy(folder.resolve("movie.mkv"), folder.resolve(name));

            assertThat(ffmpeg.probe(file).streams()).as(name).hasSize(3);
        }
    }

    @Test
    void readsText() throws InterruptedException {
        assertThat(ffmpeg.probe(folder.resolve("movie.mkv").toString()).streams()).hasSize(3);
    }

    @Test
    void namesAMissingFile() {
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.probe(folder.resolve("none.mkv")))
                .withMessageContaining("none.mkv")
                .withMessageContaining("No such file or directory")
                .withMessageContaining("Check that the file and its folder exist");
    }

    @Test
    void saysThatAFileIsNotMedia() throws IOException {
        Path text = Files.writeString(folder.resolve("notes.bin"), "not a movie");

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.probe(text))
                .withMessageContaining("damaged, incomplete or not a media file");
    }

    @Test
    void stopsFfprobeWhenInterrupted() {
        Thread.currentThread().interrupt();

        assertThatExceptionOfType(InterruptedException.class)
                .isThrownBy(() -> ffmpeg.probe(folder.resolve("movie.mkv")));
    }

    @Test
    void knowsItsVersion() {
        assertThat(ffmpeg.version()).isNotBlank();
    }
}
