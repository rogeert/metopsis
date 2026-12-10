package com.metopsis.server.events;

import com.metopsis.server.MetopsisServerProperties;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * {@code GET /api/events}: job events as server-sent events.
 *
 * <ul>
 *   <li>{@code connected}: first event, its id is where to resume if nothing else arrives;
 *   <li>{@code job-*} ({@code JobEventView}): the event name is the type, the id is {@code
 *       <instance>-<sequence>};
 *   <li>{@code reset}: the events since {@code Last-Event-ID} are no longer available; refetch
 *       {@code /api/jobs}.
 * </ul>
 *
 * Open the stream before fetching the job list, and keep the snapshot with the higher {@code
 * version}: then nothing is missed between the two. EventSource reconnects by itself and sends
 * {@code Last-Event-ID}.
 */
@RestController
public class EventsController {

  private static final Logger LOG = LoggerFactory.getLogger(EventsController.class);
  private static final AtomicLong CONNECTIONS = new AtomicLong();

  private final JobEventHub hub;
  private final MetopsisServerProperties.Events config;

  public EventsController(JobEventHub hub, MetopsisServerProperties properties) {
    this.hub = hub;
    this.config = properties.events();
  }

  @GetMapping(path = "/api/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter events(@RequestHeader(name = "Last-Event-ID", required = false) String lastEventId) {
    SseEmitter emitter = new SseEmitter(config.maxConnection().toMillis());
    JobEventHub.Subscription subscription = hub.subscribe(Optional.ofNullable(lastEventId));
    emitter.onCompletion(subscription::close);
    emitter.onTimeout(() -> {
      subscription.close();
      emitter.complete();
    });
    emitter.onError(e -> subscription.close());
    Thread.ofVirtual()
        .name("metopsis-sse-" + CONNECTIONS.incrementAndGet())
        .start(() -> stream(subscription, emitter));
    return emitter;
  }

  private void stream(JobEventHub.Subscription subscription, SseEmitter emitter) {
    try (subscription) {
      while (true) {
        JobEventHub.Item item = subscription.next(config.heartbeat());
        switch (item) {
          case null -> emitter.send(SseEmitter.event().comment("keep-alive"));
          case JobEventHub.Item.Connected c ->
              emitter.send(SseEmitter.event().id(c.id()).name("connected").data(Map.of("id", c.id()), MediaType.APPLICATION_JSON));
          case JobEventHub.Item.Event e ->
              emitter.send(SseEmitter.event().id(e.id()).name(e.view().type()).data(e.view(), MediaType.APPLICATION_JSON));
          case JobEventHub.Item.Reset r ->
              emitter.send(SseEmitter.event().id(r.id()).name("reset").data(Map.of("id", r.id()), MediaType.APPLICATION_JSON));
          case JobEventHub.Item.Closed c -> {
            emitter.complete();
            return;
          }
        }
      }
    } catch (IOException | IllegalStateException clientGone) {
      // the client disconnected or the emitter timed out: the subscription is closed by try
      LOG.debug("Event stream ended: {}", clientGone.toString());
    } catch (RuntimeException e) {
      // e.g. a view that cannot be serialized: end the response, or the client waits for
      // max-connection without events or heartbeats, and never reconnects
      LOG.warn("Event stream failed", e);
      emitter.completeWithError(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      emitter.complete();
    }
  }
}
