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
 */
@ConfigurationProperties("metopsis.server")
@Validated
public record MetopsisServerProperties(
    @DefaultValue(".") @NotBlank String jobsDirectory,
    @Valid @DefaultValue Events events,
    @Valid @DefaultValue Security security,
    @Valid @DefaultValue Ui ui,
    @Valid @DefaultValue List<Source> sources,
    @Valid @DefaultValue Library library) {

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
