package com.metopsis.server.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.metopsis.server.api.view.LibraryView;
import com.metopsis.server.api.view.PlacementView;
import com.metopsis.server.api.view.SourceListingView;
import com.metopsis.server.api.view.SourceView;
import com.metopsis.server.api.view.StreamKind;
import com.metopsis.server.api.view.StreamView;
import com.metopsis.server.api.view.TitleKind;
import com.metopsis.server.api.view.TitleView;
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.command.StreamSpecifier;
import com.metopsis.server.TestSupport;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "metopsis.engine.shutdown-grace=200ms")
@AutoConfigureMockMvc
@EnabledIf("com.metopsis.server.TestSupport#ffmpegAvailable")
class LibraryApiTest {

  private static final Path DIR = TestSupport.tempDirectory();
  private static final Path INBOX = DIR.resolve("inbox");
  private static final Path LIBRARY = DIR.resolve("library");

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) throws Exception {
    Files.createDirectories(INBOX.resolve("Severance/Season 1"));
    Files.createDirectories(LIBRARY);
    registry.add("metopsis.server.sources[0].name", () -> "inbox");
    registry.add("metopsis.server.sources[0].path", INBOX::toString);
    registry.add("metopsis.server.library.root", LIBRARY::toString);
  }

  /** {@code Severance.S01E03.mkv}: video, Italian and English audio, English SubRip. */
  @BeforeAll
  static void media() throws Exception {
    // before the context (and its property source) exists
    Files.createDirectories(INBOX.resolve("Severance/Season 1"));
    Path srt = DIR.resolve("en.srt");
    Files.writeString(srt, "1\n00:00:00,200 --> 00:00:00,800\nHello\n");
    FFmpeg.of(FFmpegBinary.locate())
        .run(
            FFmpegCommand.create()
                .global(g -> g.withOverwrite(true))
                .input(Input.lavfi("testsrc2=size=320x240:rate=25:duration=1"))
                .input(Input.lavfi("sine=frequency=440:sample_rate=48000:duration=1"))
                .input(Input.lavfi("sine=frequency=660:sample_rate=48000:duration=1"))
                .input(Input.of(srt))
                .output(
                    Output.to(INBOX.resolve("Severance/Season 1/Severance.S01E03.1080p.WEB-DL.mkv"))
                        .map(StreamSpecifier.video(0).fromInput(0))
                        .map(StreamSpecifier.audio(0).fromInput(1))
                        .map(StreamSpecifier.audio(0).fromInput(2))
                        .map(StreamSpecifier.subtitle(0).fromInput(3))
                        .videoCodec("libx264")
                        .option("-preset", "ultrafast")
                        .audioCodec("aac")
                        .subtitleCodec("srt")
                        .option("-metadata:s:a:0", "language=ita")
                        .option("-metadata:s:a:1", "language=eng")
                        .option("-metadata:s:s:0", "language=eng")))
        .orThrow();
    Files.copy(INBOX.resolve("Severance/Season 1/Severance.S01E03.1080p.WEB-DL.mkv"), INBOX.resolve("S01E04.mkv"));
    Files.writeString(INBOX.resolve("notes.txt"), "not media");
    Files.writeString(INBOX.resolve("broken.mkv"), "not really matroska");
  }

  @Autowired MockMvc mvc;
  @Autowired JsonMapper json;

  private MockHttpServletResponse call(RequestBuilder request) throws Exception {
    return mvc.perform(request).andReturn().getResponse();
  }

  private <T> T read(MockHttpServletResponse response, Class<T> type) throws Exception {
    assertEquals(200, response.getStatus(), response.getContentAsString());
    return json.readValue(response.getContentAsString(), type);
  }

  private MockHttpServletResponse place(TitleView title, String folderTemplate, String fileTemplate) throws Exception {
    Map<String, Object> body = new java.util.HashMap<>();
    body.put("title", title);
    body.put("folderTemplate", folderTemplate);
    body.put("fileTemplate", fileTemplate);
    return call(post("/api/library:place").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
  }

  @Test
  void describesTheLibraryAndItsSources() throws Exception {
    LibraryView library = read(call(get("/api/library")), LibraryView.class);
    assertEquals(LIBRARY.toAbsolutePath().normalize().toString(), library.root());
    assertEquals("hls", library.packageFolder());
    assertEquals("shows/{show}/s{season:00}/e{episode:00}", library.templates().episodeFolder());
    assertEquals(List.of("inbox"), library.sources().stream().map(s -> s.name()).toList());
  }

  @Test
  void browsesInsideARootOnly() throws Exception {
    SourceListingView root = read(call(get("/api/sources/inbox/entries")), SourceListingView.class);
    assertEquals(List.of("Severance", "broken.mkv", "notes.txt", "S01E04.mkv"), root.entries().stream().map(e -> e.name()).toList());
    SourceListingView season = read(call(get("/api/sources/inbox/entries").param("path", "Severance/Season 1")), SourceListingView.class);
    assertEquals("Severance/Season 1/Severance.S01E03.1080p.WEB-DL.mkv", season.entries().getFirst().path());

    assertEquals(403, call(get("/api/sources/inbox/entries").param("path", "../library")).getStatus());
    assertEquals(404, call(get("/api/sources/nope/entries")).getStatus());
    assertEquals(404, call(get("/api/sources/inbox/entries").param("path", "missing")).getStatus());
  }

  @Test
  void probesAFileWithItsStreamsAndWhatItProbablyIs() throws Exception {
    SourceView source =
        read(call(get("/api/sources/inbox/probe").param("path", "Severance/Season 1/Severance.S01E03.1080p.WEB-DL.mkv")), SourceView.class);
    assertTrue(Path.of(source.file()).isAbsolute());
    assertEquals(new TitleView(TitleKind.EPISODE, null, null, "Severance", 1, 3), source.title());
    List<StreamView> streams = source.streams();
    assertEquals(List.of(StreamKind.VIDEO, StreamKind.AUDIO, StreamKind.AUDIO, StreamKind.SUBTITLE), streams.stream().map(StreamView::kind).toList());
    StreamView english = streams.get(2);
    assertEquals(2, english.index());
    assertEquals(2, english.position(), "the second audio track: an hls-audio track: 2");
    assertEquals("eng", english.language());
    assertEquals("en", english.folder());
    assertEquals("m4a", english.extension());
    assertTrue(english.packageable());
    StreamView subs = streams.get(3);
    assertTrue(subs.textBased() && subs.packageable());
    assertEquals("srt", subs.extension());
    assertEquals(320, streams.getFirst().width());
    assertNull(streams.getFirst().folder());

    SourceView loose = read(call(get("/api/sources/inbox/probe").param("path", "S01E04.mkv")), SourceView.class);
    assertNull(loose.title(), "the root's own folder (inbox) is no show's name");
    SourceView byFile = read(call(get("/api/sources:probe").param("file", source.file())), SourceView.class);
    assertEquals(source.path(), byFile.path(), "a job's input, by its absolute path");
    assertEquals(403, call(get("/api/sources:probe").param("file", LIBRARY.toAbsolutePath().toString())).getStatus(), "outside the source folders");
    assertEquals(400, call(get("/api/sources/inbox/probe").param("path", "notes.txt")).getStatus(), "only media files are probed");
    assertEquals(422, call(get("/api/sources/inbox/probe").param("path", "broken.mkv")).getStatus(), "FFprobe cannot read it");
    assertEquals(400, call(get("/api/sources/inbox/probe").param("path", "Severance")).getStatus());
  }

  @Test
  void placesATitleAndSaysWhatItsPackageHas() throws Exception {
    TitleView episode = new TitleView(TitleKind.EPISODE, "In Perpetuity", null, "Severance", 1, 3);
    PlacementView placed = read(place(episode, null, null), PlacementView.class);
    assertEquals("shows/Severance/s01/e03", placed.relativeFolder());
    assertEquals(LIBRARY.resolve("shows/Severance/s01/e03/hls").toAbsolutePath().normalize().toString(), placed.packageFolder());
    assertEquals("Severance - S01E03", placed.fileName());
    assertFalse(placed.packageExists());

    Path pkg = Path.of(placed.packageFolder());
    Files.createDirectories(pkg);
    Files.writeString(pkg.resolve("master.m3u8"), """
        #EXTM3U
        #EXT-X-VERSION:7
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Italiano",LANGUAGE="it",DEFAULT=YES,AUTOSELECT=YES,URI="audio/it/playlist.m3u8"
        #EXT-X-STREAM-INF:BANDWIDTH=1000000,CODECS="avc1.64001f,mp4a.40.2",AUDIO="audio"
        video/720p/playlist.m3u8
        """);
    Files.writeString(Path.of(placed.folder()).resolve("Severance - S01E03.it.srt"), "1");
    Files.writeString(Path.of(placed.folder()).resolve("notes.txt"), "not the title's");
    PlacementView again = read(place(episode, null, null), PlacementView.class);
    assertTrue(again.packageExists());
    assertEquals(List.of("audio/it"), again.tracks());
    assertEquals(List.of("Severance - S01E03.it.srt"), again.files(), "only the title's own files: new ones are named apart");

    PlacementView custom = read(place(episode, "TV/{show}/Season {season}/{show} {season}x{episode:00}[ - {title}]", "{show} {season}x{episode:00}"), PlacementView.class);
    assertEquals("TV/Severance/Season 1/Severance 1x03 - In Perpetuity", custom.relativeFolder());
    assertEquals("Severance 1x03", custom.fileName());
  }

  @Test
  void inspectsAFolderChosenByHand() throws Exception {
    Path custom = DIR.resolve("custom/Arrival");
    Files.createDirectories(custom.resolve("hls"));
    Files.writeString(custom.resolve("hls/master.m3u8"), """
        #EXTM3U
        #EXT-X-STREAM-INF:BANDWIDTH=1000000,CODECS="avc1.64001f"
        video/720p/playlist.m3u8
        """);
    Files.writeString(custom.resolve("arrival.en.srt"), "1");
    MockHttpServletResponse response =
        call(post("/api/library:inspect").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("folder", custom.toString(), "fileName", "arrival"))));
    PlacementView view = read(response, PlacementView.class);
    assertEquals(custom.resolve("hls").toString(), view.packageFolder());
    assertTrue(view.packageExists(), "an existing package is not packaged over by mistake");
    assertEquals(List.of(), view.tracks());
    assertEquals(List.of("arrival.en.srt"), view.files());
    assertEquals("", view.relativeFolder());

    Map<String, Object> relative = json.readValue(
        call(post("/api/library:inspect").contentType(MediaType.APPLICATION_JSON).content("{\"folder\":\"out/x\",\"fileName\":\"x\"}")).getContentAsString(),
        new TypeReference<>() {});
    assertEquals("folder", relative.get("field"));
  }

  @Test
  void aPlacementProblemNamesTheFieldAndPosition() throws Exception {
    TitleView movie = new TitleView(TitleKind.MOVIE, "Arrival", null, null, null, null);
    Map<String, Object> typo = json.readValue(place(movie, "movies/{titel}", null).getContentAsString(), new TypeReference<>() {});
    assertEquals(400, typo.get("status"));
    assertEquals("folderTemplate", typo.get("field"));
    assertEquals(7, typo.get("position"));
    assertEquals("{titel} is not a movie field (known: {title}, {year})", typo.get("detail"));

    Map<String, Object> noYear = json.readValue(place(movie, "movies/{title} ({year})", null).getContentAsString(), new TypeReference<>() {});
    assertEquals("folderTemplate", noYear.get("field"));
    assertTrue(((String) noYear.get("detail")).startsWith("{year} is unknown for this movie"), noYear.toString());

    Map<String, Object> noShow =
        json.readValue(place(new TitleView(TitleKind.EPISODE, null, null, " ", 1, 1), null, null).getContentAsString(), new TypeReference<>() {});
    assertEquals("title", noShow.get("field"));
  }
}
