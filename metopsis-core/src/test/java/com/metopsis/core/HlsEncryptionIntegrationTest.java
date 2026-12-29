package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Makes encrypted packages, and lets FFmpeg play them from a small web server that has the key. */
@Timeout(120)
class HlsEncryptionIntegrationTest {

    private static FFmpeg ffmpeg;

    @TempDir
    private static Path films;

    @TempDir
    private Path results;

    private HttpServer server;
    private ExecutorService answers;
    private HlsKey key;

    @BeforeAll
    static void makeFilm() throws Exception {
        ffmpeg = InstalledFFmpeg.get();
        Files.writeString(films.resolve("en.srt"), "1\n00:00:02,000 --> 00:00:04,000\nHello\n");
        InstalledFFmpeg.generate(films, "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=8", "-f", "lavfi", "-i",
                "sine=d=8", "-i", "en.srt", "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "flac", "-c:s", "srt",
                "-metadata:s:a", "language=eng", "-metadata:s:s", "language=eng", "film.mkv");
    }

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        key = HlsKey.random(address("/key"));
        server.createContext("/", exchange -> {
            Path file = results.resolve(exchange.getRequestURI().getPath().substring(1));
            byte[] answer = file.endsWith("key") ? key.bytes() : Files.readAllBytes(file);
            exchange.sendResponseHeaders(200, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        // FFmpeg reads several tracks at once. One thread would wait for a track that isn't read yet.
        answers = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(answers);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        answers.shutdownNow();
    }

    private String address(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    private HlsPackage encrypted(HlsSegmentFormat format) throws InterruptedException {
        return HlsPackage.of(ffmpeg.probe(films.resolve("film.mkv")), results.resolve("stream"))
                .preset(Preset.ULTRAFAST).segmentFormat(format).encryptedWith(key);
    }

    /** What FFmpeg decodes, as a checksum for each stream. Fails if anything in it is broken. */
    private String contentOf(String film) throws Exception {
        Path sums = results.resolve("sums.txt");
        InstalledFFmpeg.generate(results, "-xerror", "-i", film, "-map", "0:v:0", "-map", "0:a", "-f", "streamhash",
                sums.toString());
        return Files.readString(sums);
    }

    @ParameterizedTest
    @EnumSource
    void playsLikeOneThatIsNotEncrypted(HlsSegmentFormat format) throws Exception {
        HlsPackage hls = encrypted(format);
        ffmpeg.run(HlsPackage.of(ffmpeg.probe(films.resolve("film.mkv")), results.resolve("open"))
                .preset(Preset.ULTRAFAST).segmentFormat(format));

        ffmpeg.run(hls);

        assertThat(contentOf(address("/stream/master.m3u8"))).isEqualTo(contentOf(address("/open/master.m3u8")));
        String ending = format.ending();
        for (String track : List.of("video/360p", "audio/en")) {
            List<String> playlist = Files.readAllLines(results.resolve("stream").resolve(track).resolve("index.m3u8"));
            String line = "#EXT-X-KEY:METHOD=AES-128,URI=\"" + key.address() + "\"";
            assertThat(playlist).containsOnlyOnce(line).endsWith("#EXT-X-ENDLIST");
            assertThat(playlist.get(playlist.indexOf(line) + 1)).startsWith("#EXTINF:");
            for (String name : List.of("00000", "00001")) {
                byte[] open = Files.readAllBytes(results.resolve("open").resolve(track).resolve(name + ending));
                byte[] closed = Files.readAllBytes(results.resolve("stream").resolve(track).resolve(name + ending));
                assertThat(closed).hasSize(open.length / 16 * 16 + 16).isNotEqualTo(open);
            }
        }
        assertThat(results.resolve("stream/subtitles/en/subtitles.vtt")).content().contains("Hello");
        try (Stream<Path> files = Files.walk(results.resolve("stream"))) {
            assertThat(files.map(Path::toString)).noneMatch(name -> name.endsWith(".tmp"));
        }
    }

    /** The key must not be where others can see it, such as in the list of processes. */
    @Test
    void tellsFFmpegNothingAboutTheKey() throws Exception {
        assertThat(encrypted(HlsSegmentFormat.FMP4).arguments()).noneMatch(argument -> argument.contains(key.address())
                || argument.contains(HexFormat.of().formatHex(key.bytes())));
    }

    @Test
    void addsOnlyEncryptedSoundToAnEncryptedPackage() throws Exception {
        ffmpeg.run(encrypted(HlsSegmentFormat.FMP4));
        MediaInfo film = ffmpeg.probe(films.resolve("film.mkv"));
        HlsPackage more = HlsPackage.of(film, results.resolve("stream")).addToExisting()
                .language(film.audioStreams().getFirst(), "it").subtitleTracks(List.of());

        assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(() -> ffmpeg.start(more))
                .withMessageContaining("Call encryptedWith(...)");
        ffmpeg.run(more.encryptedWith(key));

        assertThat(contentOf(address("/stream/master.m3u8")).lines()).filteredOn(line -> !line.startsWith("#"))
                .hasSize(3);
        ffmpeg.run(HlsPackage.of(film, results.resolve("stream")).addToExisting().audioTracks(List.of())
                .language(film.subtitleStreams().getFirst(), "it"));
        assertThat(results.resolve("stream/subtitles/it")).isDirectory();
    }

    /** Neither after a failure at the end, nor after a stop before there was anything to play. */
    @Test
    void leavesNothingReadableBehind() throws Exception {
        MediaInfo film = ffmpeg.probe(films.resolve("film.mkv"));
        Path stream = results.resolve("stream");
        Input broken = Input.of(films.resolve("film.mkv")).startAt(Duration.ofHours(1));
        assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(
                () -> ffmpeg.run(HlsPackage.of(broken, film, stream).preset(Preset.ULTRAFAST).encryptedWith(key)));
        assertThat(stream).isEmptyDirectory();

        Input endless = Input.of(films.resolve("film.mkv")).option("-re").option("-stream_loop", "-1");
        try (FFmpegRun run = ffmpeg.start(HlsPackage.of(endless, film, stream).preset(Preset.ULTRAFAST)
                .segmentLength(Duration.ofSeconds(1)).encryptedWith(key))) {
            Path begun = stream.resolve("video/360p").resolve(HlsLayout.START_FILE);
            while (!Files.exists(begun) && run.isRunning()) {
                Thread.sleep(50);
            }
            assertThat(begun).exists();
            // With Chocolatey on Windows, the process that was started is only a launcher.
            run.handle().descendants().forEach(ProcessHandle::destroyForcibly);
            run.handle().destroyForcibly();
            // Whether that is a failure or an abort depends on what FFmpeg logged before.
            catchThrowable(run::await);
        }
        assertThat(stream).isEmptyDirectory();
    }

    @Test
    void encryptsWhatWasStoppedEarly() throws Exception {
        Input slow = Input.of(films.resolve("film.mkv")).option("-re");
        MediaInfo film = ffmpeg.probe(films.resolve("film.mkv"));
        try (FFmpegRun run = ffmpeg.start(HlsPackage.of(slow, film, results.resolve("stream")).sizes(HlsSize.P240)
                .preset(Preset.ULTRAFAST).segmentLength(Duration.ofSeconds(1)).encryptedWith(key))) {
            Thread.sleep(3000);
            run.stop();
            run.await();
        }

        assertThat(results.resolve("stream/video/240p/index.m3u8")).content().contains("#EXT-X-KEY");
        assertThat(contentOf(address("/stream/master.m3u8"))).isNotEmpty();
    }
}
