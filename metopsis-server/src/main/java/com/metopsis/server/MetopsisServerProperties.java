package com.metopsis.server;

import com.metopsis.server.library.LibraryLayout;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * {@code metopsis.server.*} configuration.
 *
 * @param jobsDirectory relative paths in submitted job files resolve against it, itself relative
 *     to the server's working directory. Text, not a {@code Path}: Spring binds {@code Path}
 *     through a resource lookup, which in a web app turns {@code .} into the servlet container's
 *     temporary docbase.
 * @param sources the folders the UI may browse and probe sources in; nothing outside them
 * @param library where movies and episodes go, and how their folders are named
 * @param playback signed links to packages served by the nginx in {@code deploy/hls-nginx}
 */
@ConfigurationProperties("metopsis.server")
@Validated
public record MetopsisServerProperties(
    @DefaultValue(".") @NotBlank String jobsDirectory,
    @Valid @DefaultValue Events events,
    @Valid @DefaultValue Security security,
    @Valid @DefaultValue Ui ui,
    @Valid @DefaultValue List<Source> sources,
    @Valid @DefaultValue Library library,
    @Valid @DefaultValue Playback playback) {

  public MetopsisServerProperties {
    sources = sources == null ? List.of() : List.copyOf(sources);
  }

  /** {@link #jobsDirectory()} as an absolute path, against the working directory. */
  public Path jobsPath() {
    return Path.of(jobsDirectory).toAbsolutePath().normalize();
  }

  /**
   * The {@code /api/events} stream.
   *
   * @param bufferSize events kept for {@code Last-Event-ID} resume; older ones trigger a {@code
   *     reset}
   * @param subscriberQueue events queued per client before a slow client is disconnected (it
   *     reconnects and resumes from the buffer)
   * @param heartbeat a comment line is sent after this much silence, so proxies keep the
   *     connection and dead clients are noticed
   * @param maxConnection connections are closed after this long; EventSource reconnects and resumes
   */
  public record Events(
      @DefaultValue("1000") @Min(1) int bufferSize,
      @DefaultValue("10000") @Min(1) int subscriberQueue,
      @DefaultValue("15s") @NotNull Duration heartbeat,
      @DefaultValue("30m") @NotNull Duration maxConnection) {

    public Events {
      // zero would turn the stream loop into a busy loop of keep-alives
      if (heartbeat != null && heartbeat.compareTo(Duration.ofMillis(100)) < 0) {
        throw new IllegalArgumentException("metopsis.server.events.heartbeat must be at least 100ms, got " + heartbeat);
      }
      if (maxConnection != null && maxConnection.compareTo(Duration.ofSeconds(1)) < 0) {
        throw new IllegalArgumentException("metopsis.server.events.max-connection must be at least 1s, got " + maxConnection);
      }
    }
  }

  /**
   * A folder sources are picked from.
   *
   * @param name what the API calls it: letters, digits, {@code -} and {@code _}
   * @param path the folder; relative paths resolve against the working directory. Text, for the
   *     reason given for {@code jobsDirectory}
   */
  public record Source(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]+") String name, @NotBlank String path) {

    public Path absolutePath() {
      return Path.of(path).toAbsolutePath().normalize();
    }
  }

  /**
   * Where titles go: {@code <root>/<folder template>/<package folder>} for an HLS package, and
   * {@code <root>/<folder template>/<file template>.<lang>.<ext>} for extracted files.
   *
   * @param root unset: no library; outputs are chosen by hand
   * @param packageFolder the package's folder inside a title's folder; empty for the title's
   *     folder itself
   * @param templates checked at startup: a typo stops the server with its position
   */
  public record Library(String root, @DefaultValue(LibraryLayout.PACKAGE_FOLDER) String packageFolder, @Valid @DefaultValue Templates templates) {

    public Optional<Path> rootPath() {
      return root == null || root.isBlank() ? Optional.empty() : Optional.of(Path.of(root).toAbsolutePath().normalize());
    }
  }

  /**
   * Links to HLS packages for the nginx in {@code deploy/hls-nginx}. The token key is not here: it
   * comes from the environment variable {@code METOPSIS_PLAYBACK_TOKEN_KEY} (the same 32 bytes,
   * base64, as nginx's {@code HLS_TOKEN_KEY}), so it is never in a file of the repository.
   *
   * @param baseUrl nginx as browsers reach it; the self-check reaches it there too
   * @param mediaRoot what nginx serves as {@code /media}; unset: the library root
   * @param keyStore the content keys of encrypted packages (nginx's {@code /keys}); outside the
   *     media root. Unset: job files asking for {@code encryption: aes-128} are refused
   * @param defaultTtl how long a link works when the request does not say
   * @param maxTtl the longest a link may work
   * @param defaultPrefix the URL prefix of packages that are neither movies nor episodes
   */
  public record Playback(
      @DefaultValue("http://localhost:8088") @NotBlank String baseUrl,
      String mediaRoot,
      String keyStore,
      @DefaultValue("2h") @NotNull Duration defaultTtl,
      @DefaultValue("24h") @NotNull Duration maxTtl,
      @DefaultValue("v") @NotBlank @Pattern(regexp = "[a-z][a-z0-9-]{0,15}") String defaultPrefix) {

    public Playback {
      if (defaultTtl != null && maxTtl != null && (defaultTtl.isNegative() || defaultTtl.isZero() || defaultTtl.compareTo(maxTtl) > 0)) {
        throw new IllegalArgumentException("metopsis.server.playback.default-ttl must be positive and at most max-ttl, got " + defaultTtl);
      }
      if (baseUrl != null && baseUrl.endsWith("/")) {
        baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
      }
    }

    public Optional<Path> keyStorePath() {
      return keyStore == null || keyStore.isBlank() ? Optional.empty() : Optional.of(Path.of(keyStore).toAbsolutePath().normalize());
    }

    /** {@link #mediaRoot()}, else {@code library}'s root. */
    public Optional<Path> mediaRootPath(Library library) {
      return mediaRoot == null || mediaRoot.isBlank() ? library.rootPath() : Optional.of(Path.of(mediaRoot).toAbsolutePath().normalize());
    }
  }

  /** The default layout templates; see {@code LayoutTemplate} for the syntax. */
  public record Templates(
      @DefaultValue(LibraryLayout.Templates.MOVIE_FOLDER) @NotBlank String movieFolder,
      @DefaultValue(LibraryLayout.Templates.MOVIE_FILE) @NotBlank String movieFile,
      @DefaultValue(LibraryLayout.Templates.EPISODE_FOLDER) @NotBlank String episodeFolder,
      @DefaultValue(LibraryLayout.Templates.EPISODE_FILE) @NotBlank String episodeFile) {}

  /**
   * Used by the {@code oidc} profile only.
   *
   * @param rolesClaim dotted path of the JWT claim holding the roles ({@code viewer}, {@code
   *     operator}); Keycloak puts realm roles in {@code realm_access.roles}
   */
  public record Security(@DefaultValue("realm_access.roles") @NotBlank String rolesClaim) {}

  /**
   * The browser UI served from {@code /}.
   *
   * @param oidc the client the UI logs in with; unset, the UI calls the API without a token (right
   *     for the default profile, which has no authentication)
   */
  public record Ui(@Valid Oidc oidc) {

    /**
     * A public OIDC client (authorization code + PKCE; no secret, a browser cannot keep one).
     *
     * @param authority the issuer, normally the resource server's issuer-uri
     * @param clientId the client registered for the UI, with {@code <server>/callback} as a
     *     redirect URI
     * @param scope requested scopes
     */
    public record Oidc(@NotBlank String authority, @NotBlank String clientId, @DefaultValue("openid profile") @NotBlank String scope) {}
  }
}
