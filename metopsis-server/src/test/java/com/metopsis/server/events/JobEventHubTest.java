package com.metopsis.server.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.metopsis.engine.Job;
import com.metopsis.engine.JobEvent;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobSpec;
import com.metopsis.engine.json.JsonPayloadCodec;
import com.metopsis.engine.task.WriteFileTask;
import com.metopsis.server.api.JobViews;
import com.metopsis.server.events.JobEventHub.Item;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class JobEventHubTest {

  private static final Duration NOW = Duration.ZERO;
  private static final Instant T = Instant.parse("2026-12-06T10:00:00Z");

  private final JobViews views = new JobViews(JsonPayloadCodec.withBuiltIns(), JsonMapper.builder().build());

  private static JobEvent event(String name) {
    Job job = Job.create(JobId.random(), Optional.of("g"), JobSpec.of(name, new WriteFileTask(Path.of("x"), "")), Set.of(), T);
    return new JobEvent.Submitted(job, T);
  }

  private static List<Item> drain(JobEventHub.Subscription s) throws InterruptedException {
    List<Item> items = new ArrayList<>();
    Item item;
    while ((item = s.next(NOW)) != null) {
      items.add(item);
    }
    return items;
  }

  private static List<String> names(List<Item> items) {
    return items.stream().map(i -> switch (i) {
      case Item.Connected c -> "connected " + c.id();
      case Item.Event e -> e.view().job().name() + " " + e.id();
      case Item.Reset r -> "reset " + r.id();
      case Item.Closed c -> "closed";
    }).toList();
  }

  @Test
  void deliversLiveEventsAfterConnected() throws Exception {
    JobEventHub hub = new JobEventHub(views, 10, 10, "i");
    hub.publish(event("before"));
    JobEventHub.Subscription s = hub.subscribe(Optional.empty());
    hub.publish(event("a"));
    List<Item> items = drain(s);
    assertEquals(List.of("connected i-1", "a i-2"), names(items));
    Item.Event a = (Item.Event) items.get(1);
    assertEquals("job-submitted", a.view().type());
    assertEquals(2, a.view().sequence());
    assertEquals("g", a.view().job().group());
  }

  @Test
  void resumeReplaysExactlyTheMissedEventsThenContinues() throws Exception {
    JobEventHub hub = new JobEventHub(views, 10, 10, "i");
    hub.publish(event("a"));
    hub.publish(event("b"));
    hub.publish(event("c"));
    JobEventHub.Subscription s = hub.subscribe(Optional.of("i-1"));
    hub.publish(event("d"));
    assertEquals(List.of("connected i-1", "b i-2", "c i-3", "d i-4"), names(drain(s)));

    JobEventHub.Subscription upToDate = hub.subscribe(Optional.of("i-4"));
    assertEquals(List.of("connected i-4"), names(drain(upToDate)));
  }

  @Test
  void overrunForeignOrGarbageIdsGetAReset() throws Exception {
    JobEventHub hub = new JobEventHub(views, 2, 10, "i");
    for (String n : List.of("a", "b", "c", "d", "e")) {
      hub.publish(event(n));
    }
    // buffer holds i-4, i-5: resuming from i-3 is still complete, from i-2 it is not
    assertEquals(List.of("connected i-3", "d i-4", "e i-5"), names(drain(hub.subscribe(Optional.of("i-3")))));
    assertEquals(List.of("connected i-2", "reset i-5"), names(drain(hub.subscribe(Optional.of("i-2")))));
    assertEquals(List.of("connected other-3", "reset i-5"), names(drain(hub.subscribe(Optional.of("other-3")))));
    assertEquals(List.of("connected i-99", "reset i-5"), names(drain(hub.subscribe(Optional.of("i-99")))));
    assertEquals(List.of("connected nonsense", "reset i-5"), names(drain(hub.subscribe(Optional.of("nonsense")))));
  }

  @Test
  void aSlowSubscriberIsClosedInsteadOfBlockingPublishers() throws Exception {
    JobEventHub hub = new JobEventHub(views, 100, 2, "i");
    JobEventHub.Subscription slow = hub.subscribe(Optional.empty());
    for (int i = 0; i < 10; i++) {
      hub.publish(event("e" + i)); // never blocks
    }
    // what was queued is still delivered, then Closed
    assertEquals(List.of("connected i-0", "e0 i-1", "e1 i-2", "closed"), names(drain(slow)));
    assertEquals(0, hub.subscriberCount());

    // resuming from i-2 would replay 8 events into a queue of 2: reset instead of overflowing again
    assertEquals(List.of("connected i-2", "reset i-10"), names(drain(hub.subscribe(Optional.of("i-2")))));
    assertEquals(List.of("connected i-8", "e8 i-9", "e9 i-10"), names(drain(hub.subscribe(Optional.of("i-8")))));
  }

  @Test
  void closeEndsEverySubscription() throws Exception {
    JobEventHub hub = new JobEventHub(views, 10, 10, "i");
    JobEventHub.Subscription s = hub.subscribe(Optional.empty());
    hub.close();
    hub.publish(event("ignored"));
    assertEquals(List.of("connected i-0", "closed"), names(drain(s)));
    assertEquals(List.of("connected i-0", "closed"), names(drain(hub.subscribe(Optional.empty()))));
  }

  @Test
  void closingASubscriptionWakesItsReaderAndStopsDelivery() throws Exception {
    JobEventHub hub = new JobEventHub(views, 10, 10, "i");
    JobEventHub.Subscription s = hub.subscribe(Optional.empty());
    s.next(NOW); // connected
    s.close(); // the client went away
    hub.publish(event("late"));
    // a reader blocked in next(heartbeat) gets Closed immediately instead of sleeping it out
    assertInstanceOf(Item.Closed.class, s.next(Duration.ofMinutes(1)));
    assertNull(s.next(NOW));
    assertEquals(0, hub.subscriberCount());
  }
}
