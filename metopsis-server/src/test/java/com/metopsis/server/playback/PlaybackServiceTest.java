package com.metopsis.server.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.server.MetopsisServerProperties;
import com.metopsis.server.api.view.PlaybackLinkRequest;
import com.metopsis.server.api.view.PlaybackLinkView;
import com.metopsis.server.api.view.PlaybackPackageView;
import com.metopsis.server.api.view.PlaybackView;
import com.metopsis.server.library.LibraryLayout;
import com.metopsis.server.playback.PlaybackTokens.Claims;
import com.metopsis.server.playback.PlaybackTokens.Route;
import com.metopsis.server.playback.PlaybackTokens.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlaybackServiceTest {

  private static final byte[] KEY = new byte[32];
  private static final Instant NOW = Instant.parse("2026-12-10T12:00:00.250Z");

  @TempDir Path root;

  @Test
  void packagesAreListedWithTheirKindIdAndEncryption() throws Exception {
    master("movies/Heat (1995)/hls", "#EXTM3U\n#EXT-X-SESSION-KEY:METHOD=AES-128,URI=\"metopsis-key:k\"\n");
    master("shows/Severance/s01/e03/hls", "#EXTM3U\n");
    master("clips/trailer", "#EXTM3U\n");
    master("movies/Hidden/.clear", "#EXTM3U\n");
    Files.writeString(Files.createDirectories(root.resolve("movies/Heat (1995)/hls/video/720p")).resolve("playlist.m3u8"), "#EXTM3U\n");

    PlaybackView view = service(Optional.of(base64Key())).view();

    assertTrue(view.configured());
    assertEquals(7200, view.defaultTtlSeconds());
    assertEquals(root.toAbsolutePath().normalize().toString(), view.mediaRoot());
    assertEquals(
        List.of("clips/trailer/master.m3u8", "movies/Heat (1995)/hls/master.m3u8", "shows/Severance/s01/e03/hls/master.m3u8"),
        view.packages().stream().map(PlaybackPackageView::path).toList());
    PlaybackPackageView clip = view.packages().get(0);
    PlaybackPackageView heat = view.packages().get(1);
    PlaybackPackageView episode = view.packages().get(2);
    assertEquals(List.of("v", "movie", "episode"), List.of(clip.prefix(), heat.prefix(), episode.prefix()));
    assertEquals(List.of("clips/trailer", "Heat (1995)", "Severance/s01/e03"), List.of(clip.title(), heat.title(), episode.title()));
    assertEquals(List.of(false, true, false), List.of(clip.encrypted(), heat.encrypted(), episode.encrypted()));
    assertTrue(heat.contentId().matches("[1-9][0-9]{5}"));
    assertEquals(heat.contentId(), PlaybackPackages.defaultContentId("movies/Heat (1995)/hls/master.m3u8"), "stable");
  }

  @Test
  void aLinkIsAMasterTokenNginxCanOpen() throws Exception {
    master("movies/Heat (1995)/hls", "#EXTM3U\n");

    PlaybackLinkView link = service(Optional.of(base64Key())).link(new PlaybackLinkRequest("movies/Heat (1995)/hls/master.m3u8", "3234", 600L, "203.0.113.7"));

    assertEquals("movie", link.prefix());
    assertEquals(Instant.parse("2026-12-10T12:10:00Z"), link.expiresAt());
    String prefix = "http://localhost:8088/movie/3234/master/";
    assertTrue(link.url().startsWith(prefix), link.url());
    assertFalse(link.url().contains("Heat") || link.url().contains("m3u8"));
    Claims claims = new PlaybackTokens(KEY).open(new Route("movie", "3234", Type.MASTER), link.url().substring(prefix.length())).orElseThrow();
    assertEquals(new Claims("movies/Heat (1995)/hls/master.m3u8", link.expiresAt(), Optional.of("203.0.113.7")), claims);
  }

  @Test
  void boundAddressesAreWrittenTheWayNginxWritesRemoteAddr() {
    assertEquals("203.0.113.7", PlaybackService.canonicalIp("203.0.113.7"));
    assertEquals("203.0.113.7", PlaybackService.canonicalIp("::FFFF:203.0.113.7"));
    assertEquals("2001:db8::1", PlaybackService.canonicalIp("2001:DB8::1"));
    assertEquals("2001:db8::1", PlaybackService.canonicalIp("2001:0db8:0:0::0001"));
    assertEquals("2001:db8::1:0:0:1", PlaybackService.canonicalIp("2001:db8:0:0:1:0:0:1"));
    assertEquals("2001:db8:0:1:1:1:1:1", PlaybackService.canonicalIp("2001:db8:0:1:1:1:1:1"));
    assertEquals("::1", PlaybackService.canonicalIp("0:0:0:0:0:0:0:1"));
    assertEquals("::", PlaybackService.canonicalIp("0::0"));
    assertEquals("fe80::", PlaybackService.canonicalIp("fe80:0:0:0:0:0:0:0"));
    for (String bad : List.of("1.2.3", "300.1.1.1", "abc", "a.b", "1:2:3", "::1%eth0", "example.com")) {
      assertThrows(PlaybackException.class, () -> PlaybackService.canonicalIp(bad), bad);
    }
  }

  @Test
  void defaultsApplyWhenTheRequestLeavesThemOut() throws Exception {
    master("clips/trailer", "#EXTM3U\n");

    PlaybackLinkView link = service(Optional.of(base64Key())).link(new PlaybackLinkRequest("clips/trailer/master.m3u8", null, null, " "));

    assertEquals(PlaybackPackages.defaultContentId("clips/trailer/master.m3u8"), link.contentId());
    assertEquals(Instant.parse("2026-12-10T14:00:00Z"), link.expiresAt());
    assertEquals(null, link.ip());
  }

  @Test
  void onlyMasterPlaylistsInsideTheRootAreLinked() throws Exception {
    master("movies/Heat (1995)/hls", "#EXTM3U\n");
    PlaybackService service = service(Optional.of(base64Key()));

    for (String path :
        List.of(
            "../outside.m3u8",
            "/movies/Heat (1995)/hls/master.m3u8",
            "movies/Heat (1995)/hls/../hls/master.m3u8",
            "movies\\Heat (1995)\\hls\\master.m3u8",
            "movies/Heat (1995)/hls/missing.m3u8",
            "movies/What If?/hls/master.m3u8",
            "movies/Heat (1995)/hls",
            "movies/.clear/master.m3u8",
            "")) {
      PlaybackException e = assertThrows(PlaybackException.class, () -> service.link(new PlaybackLinkRequest(path, null, null, null)), path);
      assertEquals(PlaybackException.Reason.NOT_FOUND, e.reason(), path);
    }
  }

  @Test
  void contentIdsLifetimesAndAddressesAreChecked() throws Exception {
    master("clips/trailer", "#EXTM3U\n");
    PlaybackService service = service(Optional.of(base64Key()));
    String path = "clips/trailer/master.m3u8";

    for (PlaybackLinkRequest bad :
        List.of(
            new PlaybackLinkRequest(path, "a/b", null, null),
            new PlaybackLinkRequest(path, "x".repeat(65), null, null),
            new PlaybackLinkRequest(path, null, 0L, null),
            new PlaybackLinkRequest(path, null, 86_401L, null),
            new PlaybackLinkRequest(path, null, null, "localhost"),
            new PlaybackLinkRequest(path, null, null, "1.2.3.4; rm"))) {
      PlaybackException e = assertThrows(PlaybackException.class, () -> service.link(bad), bad.toString());
      assertEquals(PlaybackException.Reason.INVALID, e.reason(), bad.toString());
    }
    assertEquals(Instant.parse("2026-12-11T12:00:00Z"), service.link(new PlaybackLinkRequest(path, null, 86_400L, "::1")).expiresAt());
  }

  @Test
  void withoutAKeyOrARootPlaybackSaysWhatIsMissing() {
    PlaybackService noKey = service(Optional.empty());
    PlaybackView view = noKey.view();
    assertFalse(view.configured());
    assertTrue(view.problem().contains(PlaybackService.TOKEN_KEY_VARIABLE), view.problem());
    PlaybackException e = assertThrows(PlaybackException.class, () -> noKey.link(new PlaybackLinkRequest("a/master.m3u8", null, null, null)));
    assertEquals(PlaybackException.Reason.NOT_CONFIGURED, e.reason());

    PlaybackService noRoot = new PlaybackService(properties(null), Optional.of(base64Key()), Clock.fixed(NOW, ZoneOffset.UTC));
    assertTrue(noRoot.view().problem().contains("media-root"), noRoot.view().problem());
  }

  @Test
  void aMalformedKeyStopsTheServer() {
    assertThrows(IllegalStateException.class, () -> service(Optional.of("not base64!")));
    assertThrows(IllegalStateException.class, () -> service(Optional.of(Base64.getEncoder().encodeToString(new byte[16]))));
  }

  private void master(String folder, String text) throws Exception {
    Files.writeString(Files.createDirectories(root.resolve(folder)).resolve("master.m3u8"), text);
  }

  private PlaybackService service(Optional<String> key) {
    return new PlaybackService(properties(root.toString()), key, Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private static String base64Key() {
    return Base64.getEncoder().encodeToString(KEY);
  }

  private static MetopsisServerProperties properties(String mediaRoot) {
    return new MetopsisServerProperties(
        ".",
        new MetopsisServerProperties.Events(10, 10, Duration.ofSeconds(15), Duration.ofMinutes(30)),
        new MetopsisServerProperties.Security("realm_access.roles"),
        new MetopsisServerProperties.Ui(null),
        List.of(),
        new MetopsisServerProperties.Library(
            null,
            LibraryLayout.PACKAGE_FOLDER,
            new MetopsisServerProperties.Templates(
                LibraryLayout.Templates.MOVIE_FOLDER, LibraryLayout.Templates.MOVIE_FILE, LibraryLayout.Templates.EPISODE_FOLDER, LibraryLayout.Templates.EPISODE_FILE)),
        new MetopsisServerProperties.Playback("http://localhost:8088/", mediaRoot, null, Duration.ofHours(2), Duration.ofHours(24), "v"));
  }
}
