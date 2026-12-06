package com.metopsis.server;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * {@code metopsis.server.*} configuration.
 *
 * @param jobsDirectory relative paths in submitted job files resolve against it
 */
@ConfigurationProperties("metopsis.server")
@Validated
public record MetopsisServerProperties(
    @DefaultValue(".") @NotNull Path jobsDirectory,
    @Valid @DefaultValue Events events,
    @Valid @DefaultValue Security security) {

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
   * Used by the {@code oidc} profile only.
   *
   * @param rolesClaim dotted path of the JWT claim holding the roles ({@code viewer}, {@code
   *     operator}); Keycloak puts realm roles in {@code realm_access.roles}
   */
  public record Security(@DefaultValue("realm_access.roles") @NotBlank String rolesClaim) {}
}
