package com.metopsis.server.playback;

import com.metopsis.server.api.view.PlaybackCheckRequest;
import com.metopsis.server.api.view.PlaybackCheckView;
import com.metopsis.server.api.view.PlaybackLinkRequest;
import com.metopsis.server.api.view.PlaybackLinkView;
import com.metopsis.server.api.view.PlaybackView;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Signed links to HLS packages served by nginx, and a self-check of nginx's protection. The
 * streams themselves never pass through here.
 */
@RestController
@RequestMapping(path = "/api/playback", produces = MediaType.APPLICATION_JSON_VALUE)
public class PlaybackController {

  private final PlaybackService service;
  private final PlaybackChecks checks;

  public PlaybackController(PlaybackService service, PlaybackChecks checks) {
    this.service = service;
    this.checks = checks;
  }

  /** Whether playback is configured, its limits, and the packages under the media root. */
  @GetMapping
  public PlaybackView playback() {
    return service.view();
  }

  /** A master playlist link; it and everything under it stop working at {@code expiresAt}. */
  @PostMapping(path = "/links", consumes = MediaType.APPLICATION_JSON_VALUE)
  public PlaybackLinkView link(@RequestBody PlaybackLinkRequest request) {
    return service.link(request);
  }

  /**
   * Requests the package from nginx as a player would, and as an attacker would: one row per
   * request, with what a protected server answers and what nginx did.
   */
  @PostMapping(path = "/checks", consumes = MediaType.APPLICATION_JSON_VALUE)
  public List<PlaybackCheckView> check(@RequestBody PlaybackCheckRequest request) throws InterruptedException {
    return checks.run(request.path());
  }
}
