package com.metopsis.server.playback;

import com.metopsis.server.api.view.PlaybackCheckView;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Asks nginx for one package the way a player and an attacker would, and reports whether each
 * answer is the protected one: valid links play and show no file names; expired, altered,
 * misplaced and plain-path requests are refused. Read-only on both sides.
 *
 * <p>The tokens it makes are short-lived (a minute) and never returned or logged.
 */
@Component
public class PlaybackChecks {

  private static final Duration TIMEOUT = Duration.ofSeconds(5);
  private static final Duration LIFETIME = Duration.ofMinutes(1);
  /** TEST-NET-1 (RFC 5737): never a real client. */
  private static final String FOREIGN_IP = "192.0.2.1";
  private static final Pattern URI_ATTRIBUTE = Pattern.compile("URI=\"([^\"]*)\"");
  private static final Set<String> FMP4_BOXES = Set.of("ftyp", "styp", "moof", "sidx", "moov");

  private final PlaybackService service;
  private final HttpClient http;

  public PlaybackChecks(PlaybackService service) {
    this.service = service;
    this.http = HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build();
  }

  private record Answer(int status, byte[] body, Optional<String> cacheControl, Optional<String> error) {
    String text() {
      return new String(body, StandardCharsets.UTF_8);
    }

    String shown() {
      return error.isPresent() ? "error" : Integer.toString(status);
    }
  }

  public List<PlaybackCheckView> run(String path) throws InterruptedException {
    PlaybackPackages.Resolved pkg = service.packages().resolve(path);
    String base = service.settings().baseUrl();
    String id = pkg.defaultContentId();
    String opaque = "^/" + Pattern.quote(pkg.prefix()) + "/" + Pattern.quote(id) + "/%s/[0-9A-Z]{40,600}$";
    Instant expires = service.now().plus(LIFETIME);
    List<PlaybackCheckView> rows = new ArrayList<>();

    String master = service.url(pkg, id, expires, Optional.empty());
    Answer m = get(master);
    List<String> masterUris = uris(m.text());
    Optional<String> leak = masterUris.stream().filter(u -> !u.matches(opaque.formatted("(playlist|key)"))).findFirst();
    rows.add(row("Master playlist", "200, no file names", m, m.status() == 200 && leak.isEmpty() && !masterUris.isEmpty(),
        leak.map(u -> "not an opaque URL: " + u).orElse(masterUris.size() + " URLs, all opaque")));

    Optional<String> variant = m.status() == 200 ? masterUris.stream().filter(u -> u.contains("/playlist/")).findFirst() : Optional.empty();
    Optional<String> segment = Optional.empty();
    Optional<String> key = Optional.empty();
    if (variant.isPresent()) {
      Answer p = get(base + variant.get());
      List<String> uris = uris(p.text());
      Optional<String> bad = uris.stream().filter(u -> !u.matches(opaque.formatted("(init|segment|key)"))).findFirst();
      rows.add(row("Media playlist", "200, no file names", p, p.status() == 200 && bad.isEmpty() && !uris.isEmpty(),
          bad.map(u -> "not an opaque URL: " + u).orElse(uris.size() + " URLs, all opaque")));
      Optional<String> init = uris.stream().filter(u -> u.contains("/init/")).findFirst();
      segment = uris.stream().filter(u -> u.contains("/segment/")).findFirst();
      key = uris.stream().filter(u -> u.contains("/key/")).findFirst();
      if (init.isPresent()) {
        Answer i = get(base + init.get());
        rows.add(row("Init segment", "200", i, i.status() == 200, i.body().length + " bytes"));
      }
    } else {
      rows.add(skipped("Media playlist", "200, no file names"));
    }

    if (segment.isPresent()) {
      Answer s = get(base + segment.get());
      rows.add(row("Media segment", "200", s, s.status() == 200, s.body().length + " bytes"));
      if (pkg.encrypted()) {
        boolean plain = isPlainFmp4(s.body());
        rows.add(row("Segment is encrypted", "not plain fMP4", s, s.status() == 200 && !plain,
            plain ? "readable without the key" : "no MP4 box at the start"));
      }
      Answer swapped = get(base + segment.get().replace("/segment/", "/key/"));
      rows.add(row("Segment token used as a key URL", "403", swapped, swapped.status() == 403, null));
    } else {
      rows.add(skipped("Media segment", "200"));
    }

    if (pkg.encrypted()) {
      if (key.isPresent()) {
        Answer k = get(base + key.get());
        boolean noStore = k.cacheControl().filter(c -> c.contains("no-store")).isPresent();
        rows.add(row("Content key", "200, 16 bytes, no-store", k, k.status() == 200 && k.body().length == 16 && noStore,
            k.body().length + " bytes, Cache-Control: " + k.cacheControl().orElse("none")));
      } else {
        rows.add(skipped("Content key", "200, 16 bytes, no-store"));
      }
    }

    Answer expired = get(service.url(pkg, id, service.now().minusSeconds(60), Optional.empty()));
    rows.add(row("Expired link", "403", expired, expired.status() == 403, null));

    Answer flipped = get(flip(master));
    rows.add(row("Link with one character changed", "403", flipped, flipped.status() == 403, null));

    String other = id.length() < 64 ? id + "0" : id.substring(0, 63);
    Answer moved = get(master.replace("/" + id + "/master/", "/" + other + "/master/"));
    rows.add(row("Link under another content id", "403", moved, moved.status() == 403, null));

    Answer foreign = get(service.url(pkg, id, expires, Optional.of(FOREIGN_IP)));
    rows.add(row("Link bound to another address", "403", foreign, foreign.status() == 403, null));

    Answer plain = get(base + "/" + encode(pkg.path()));
    rows.add(row("Plain file path", "404", plain, plain.status() == 404, null));

    Answer internal = get(base + "/_media/" + encode(pkg.path()));
    rows.add(row("Internal media location", "404", internal, internal.status() == 404, null));
    return rows;
  }

  private Answer get(String url) throws InterruptedException {
    try {
      HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).GET().build();
      HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
      return new Answer(response.statusCode(), response.body(), response.headers().firstValue("Cache-Control"), Optional.empty());
    } catch (IOException | IllegalArgumentException e) {
      return new Answer(0, new byte[0], Optional.empty(), Optional.of(e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage())));
    }
  }

  private static PlaybackCheckView row(String name, String expected, Answer answer, boolean passed, String detail) {
    String shown = answer.error().isPresent() ? answer.error().get() : detail;
    return new PlaybackCheckView(name, expected, answer.shown(), passed && answer.error().isEmpty(), shown);
  }

  private static PlaybackCheckView skipped(String name, String expected) {
    return new PlaybackCheckView(name, expected, "-", false, "not reached: an earlier check failed");
  }

  /** Every URI a playlist names: lines that are not tags, and {@code URI="..."} attributes. */
  static List<String> uris(String playlist) {
    List<String> uris = new ArrayList<>();
    for (String line : playlist.lines().map(String::strip).toList()) {
      if (line.isEmpty()) {
        continue;
      }
      if (!line.startsWith("#")) {
        uris.add(line);
        continue;
      }
      Matcher m = URI_ATTRIBUTE.matcher(line);
      while (m.find()) {
        uris.add(m.group(1));
      }
    }
    return uris;
  }

  /** A clear fMP4 segment starts with a box header: size, then a known type. */
  static boolean isPlainFmp4(byte[] bytes) {
    return bytes.length >= 8 && FMP4_BOXES.contains(new String(bytes, 4, 4, StandardCharsets.ISO_8859_1));
  }

  /** Changes one token character in the middle: still base32, no longer authentic. */
  static String flip(String url) {
    int at = url.lastIndexOf('/') + (url.length() - url.lastIndexOf('/')) / 2;
    char c = url.charAt(at);
    return url.substring(0, at) + (c == 'A' ? 'B' : 'A') + url.substring(at + 1);
  }

  private static String encode(String path) {
    return Arrays.stream(path.split("/")).map(s -> URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20")).collect(Collectors.joining("/"));
  }
}
