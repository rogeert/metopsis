package com.metopsis.core;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * The examples of the specification, as a program of their own, because they use files in the current folder. Only what
 * makes them take long is different: a smaller picture, a shorter wait, and a run that reads at playing speed.
 */
final class UsageExamples {

    private UsageExamples() {}

    public static void main(String[] args) throws InterruptedException {
        FFmpeg ffmpeg = FFmpeg.find();
        MediaInfo movie = ffmpeg.probe(Path.of("movie.mkv"));

        System.out.println(movie.duration());
        movie.videoStreams().forEach(v -> System.out.println(v.width() + "x" + v.height()));
        movie.audioStreams().forEach(a -> System.out.println(a.language() + ", " + a.channels() + " channels"));

        convertWithProgress(ffmpeg);
        decideFromWhatWasProbed(ffmpeg, movie);
        ffmpeg.run(FFmpegCommand.raw("-i", "movie.mkv", "-vf", "scale=64:-2", "-c:a", "copy", "small.mkv"));
        runInTheBackgroundAndStop(ffmpeg);
        makeAnHlsPackage(ffmpeg);
        useRecipes(ffmpeg, movie);
        chooseTheDetailsOfAPackage(ffmpeg, movie);
    }

    private static void makeAnHlsPackage(FFmpeg ffmpeg) throws InterruptedException {
        MediaInfo film = ffmpeg.probe(Path.of("movie.mkv"));
        HlsPackage hls = HlsPackage.of(film, Path.of("movie-stream"));
        ffmpeg.run(hls);
        // Give players movie-stream/master.m3u8
    }

    private static void useRecipes(FFmpeg ffmpeg, MediaInfo film) throws InterruptedException {
        ffmpeg.run(Recipes.audioOnly(film, Path.of("holiday.mp3")));
        ffmpeg.run(Recipes.thumbnail(film, Path.of("holiday.jpg")));
        ffmpeg.run(Recipes.thumbnails(film, 12, Path.of("holiday.jpg")));
        ffmpeg.run(Recipes.trim(film, Duration.ofSeconds(1), Duration.ofSeconds(3), Path.of("beach.mp4")));
        MediaInfo party = ffmpeg.probe(Path.of("beach.mp4"));
        ffmpeg.run(Recipes.join(List.of(film, party), Path.of("all.mp4")));
    }

    private static void chooseTheDetailsOfAPackage(FFmpeg ffmpeg, MediaInfo info) throws InterruptedException {
        Input part = Input.of(Path.of("movie.mkv")).startAt(Duration.ofSeconds(1)).duration(Duration.ofSeconds(3));
        HlsPackage hls = HlsPackage.of(part, info, Path.of("movie-stream"))
                .sizes(HlsSize.P1080, HlsSize.P720)
                .segmentLength(Duration.ofSeconds(4))
                .segmentFormat(HlsSegmentFormat.MPEG_TS)
                .preset(Preset.SLOW)
                .withoutUnsupportedSubtitles()
                .overwrite();
        Duration length = Duration.ofSeconds(3);
        try (FFmpegRun run = ffmpeg.start(hls, progress -> System.out.println(progress.percentOf(length)))) {
            run.await();
        }
    }

    private static void convertWithProgress(FFmpeg ffmpeg) throws InterruptedException {
        Path source = Path.of("movie.mkv");
        Duration length = ffmpeg.probe(source).duration().orElseThrow();

        FFmpegCommand command = FFmpegCommand.of(
                        Input.of(source),
                        Output.of(Path.of("movie.mp4")).videoCodec(VideoCodec.H264).crf(23).audioCodec(AudioCodec.AAC))
                .overwrite();

        ffmpeg.run(command, progress -> System.out.printf("%.0f%%%n", progress.percentOf(length)));
    }

    private static void decideFromWhatWasProbed(FFmpeg ffmpeg, MediaInfo movie) throws InterruptedException {
        VideoStream video = movie.videoStreams().getFirst();
        Output phone = Output.of(Path.of("phone.mp4"))
                .map(video)
                .map(movie.audioStreams().getFirst())
                .audioCodec(AudioCodec.AAC)
                .audioKbps(192);

        phone = video.hasCodec(VideoCodec.H264)
                ? phone.copyVideo()
                : phone.videoCodec(VideoCodec.H264).crf(20).preset(Preset.SLOW);

        ffmpeg.run(FFmpegCommand.of(Input.of(Path.of("movie.mkv")), phone));
    }

    /** Reads the input at playing speed, so that there is something to stop, and waits for less than 10 seconds. */
    private static void runInTheBackgroundAndStop(FFmpeg ffmpeg) throws InterruptedException {
        FFmpegCommand command = FFmpegCommand.of(
                Input.of(Path.of("movie.mkv")).option("-re"),
                Output.of(Path.of("stopped.mp4")).videoCodec(VideoCodec.H264).audioCodec(AudioCodec.AAC));

        try (FFmpegRun run = ffmpeg.start(command)) {
            Thread.sleep(Duration.ofMillis(1500));
            run.progress().ifPresent(p -> System.out.println("Written so far: " + p.time()));

            run.stop();
            RunResult result = run.await();
            System.out.println(result.ending()); // STOPPED: the file is shorter, but playable
        }
    }
}
