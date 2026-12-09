package com.metopsis.server.playback;

import com.metopsis.server.MetopsisServerProperties;
import com.metopsis.server.api.view.PlaybackLinkRequest;
import com.metopsis.server.api.view.PlaybackLinkView;
import com.metopsis.server.api.view.PlaybackView;
import com.metopsis.server.playback.PlaybackException.Reason;
import com.metopsis.server.playback.PlaybackTokens.Claims;
import com.metopsis.server.playback.PlaybackTokens.Route;
import com.metopsis.server.playback.PlaybackTokens.Type;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/**
 * Master playlist links for the nginx in {@code deploy/hls-nginx}. Metopsis only signs the master
 * link; nginx checks it and issues every URL below it, so Metopsis is never on the streaming path.
 *
 * <p>Needs the token key ({@value #TOKEN_KEY_VARIABLE}, never in a YAML file) and a media root;
 * without either, everything answers {@link Reason#NOT_CONFIGURED} and says which is missing. A key
 * that is set but malformed stops the server at startup.
 */
@Service
public class PlaybackService {

  /** 32 bytes, base64: the same value as nginx's {@code HLS_TOKEN_KEY}. */
  public static final String TOKEN_KEY_VARIABLE = "METOPSIS_PLAYBACK_TOKEN_KEY";

  private static final Logger LOG = LoggerFactory.getLogger(PlaybackService.class);
  private static final Pattern IP = Pattern.compile("[0-9A-Fa-f:.]{2,45}");

  private final MetopsisServerProperties.Playback settings;
  private final Optional<PlaybackTokens> tokens;
  private final Optional<PlaybackPackages> packages;
  private final Clock clock;

  @Autowired
  public PlaybackService(MetopsisServerProperties properties, Environment environment) {
    this(properties, Optional.ofNullable(environment.getProperty(TOKEN_KEY_VARIABLE)), Clock.systemUTC());
  }

  PlaybackService(MetopsisServerProperties properties, Optional<String> tokenKey, Clock clock) {
    this.settings = properties.playback();
    this.tokens = tokenKey.filter(k -> !k.isBlank()).map(PlaybackService::tokens);
    MetopsisServerProperties.Library library = properties.library();
    this.packages =
        settings
            .mediaRootPath(library)
            .map(root -> new PlaybackPackages(root, library.templates().movieFolder(), library.templates().episodeFolder(), library.packageFolder(), settings.defaultPrefix()));
    this.clock = clock;
  }

  private static PlaybackTokens tokens(String base64) {
    byte[] key;
    try {
      key = Base64.getDecoder().decode(base64.strip());
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException(TOKEN_KEY_VARIABLE + " is not base64");
    }
    if (key.length != 32) {
      throw new IllegalStateException(TOKEN_KEY_VARIABLE + " must be 32 bytes (base64 of 32 random bytes), got " + key.length);
    }
    return new PlaybackTokens(key);
  }

  public MetopsisServerProperties.Playback settings() {
    return settings;
  }

  /** Why links cannot be made; empty when they can. */
  public Optional<String> problem() {
    if (tokens.isEmpty()) {
      return Optional.of("no token key: set " + TOKEN_KEY_VARIABLE + " to nginx's HLS_TOKEN_KEY");
    }
    if (packages.isEmpty()) {
      return Optional.of("no media root: set metopsis.server.playback.media-root or metopsis.server.library.root");
    }
    return Optional.empty();
  }

  public PlaybackView view() {
    Optional<String> problem = problem();
    PlaybackPackages.Listing listing = packages.map(PlaybackPackages::list).orElse(new PlaybackPackages.Listing(List.of(), false));
    return new PlaybackView(
        problem.isEmpty(),
        problem.orElse(null),
        packages.map(p -> p.root().toString()).orElse(null),
        settings.baseUrl(),
        settings.defaultTtl().toSeconds(),
        settings.maxTtl().toSeconds(),
        listing.packages(),
        listing.truncated());
  }

  public PlaybackLinkView link(PlaybackLinkRequest request) {
    PlaybackPackages.Resolved resolved = packages().resolve(request.path());
    String contentId = request.contentId() == null || request.contentId().isBlank() ? resolved.defaultContentId() : request.contentId().strip();
    if (!PlaybackTokens.CONTENT_ID.matcher(contentId).matches()) {
      throw new PlaybackException(Reason.INVALID, "the content id must be 1-64 letters, digits, - or _");
    }
    Duration ttl = request.ttlSeconds() == null ? settings.defaultTtl() : Duration.ofSeconds(request.ttlSeconds());
    if (ttl.isNegative() || ttl.isZero() || ttl.compareTo(settings.maxTtl()) > 0) {
      throw new PlaybackException(Reason.INVALID, "the lifetime must be between 1 second and " + settings.maxTtl().toSeconds() + " seconds");
    }
    Optional<String> ip = Optional.ofNullable(request.ip()).map(String::strip).filter(s -> !s.isEmpty());
    if (ip.isPresent() && (!IP.matcher(ip.get()).matches() || !(ip.get().contains(".") || ip.get().contains(":")))) {
      throw new PlaybackException(Reason.INVALID, "not an IP address: " + ip.get());
    }
    Instant expires = clock.instant().truncatedTo(ChronoUnit.SECONDS).plus(ttl);
    String url = url(resolved, contentId, expires, ip);
    LOG.info("Playback link for {}/{} ({}) until {}, from {}", resolved.prefix(), contentId, resolved.path(), expires, ip.orElse("any address"));
    return new PlaybackLinkView(url, resolved.prefix(), contentId, expires, ip.orElse(null), resolved.encrypted());
  }

  /** A master link; nothing is logged (the self-check makes some that must fail). */
  String url(PlaybackPackages.Resolved resolved, String contentId, Instant expires, Optional<String> ip) {
    Route route = new Route(resolved.prefix(), contentId, Type.MASTER);
    return settings.baseUrl() + route.path(tokens().seal(route, new Claims(resolved.path(), expires, ip)));
  }

  PlaybackPackages packages() {
    return packages.filter(p -> tokens.isPresent()).orElseThrow(() -> new PlaybackException(Reason.NOT_CONFIGURED, problem().orElseThrow()));
  }

  Instant now() {
    return clock.instant();
  }

  private PlaybackTokens tokens() {
    return tokens.orElseThrow(() -> new PlaybackException(Reason.NOT_CONFIGURED, problem().orElseThrow()));
  }
}
