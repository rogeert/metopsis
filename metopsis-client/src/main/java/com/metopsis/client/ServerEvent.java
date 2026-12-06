package com.metopsis.client;

import com.metopsis.api.JobEventView;
import java.util.Objects;

/** What an {@link EventStream} delivers. */
public sealed interface ServerEvent {

  /** The position to resume from: {@link EventStream#lastEventId()} after this event. */
  String id();

  /**
   * The stream is (re)connected. Sent again after every automatic reconnect; anything between the
   * previous position and now follows as {@link Job} events, or a {@link Reset} if it is gone.
   */
  record Connected(String id) implements ServerEvent {
    public Connected {
      Objects.requireNonNull(id, "id");
    }
  }

  record Job(String id, JobEventView event) implements ServerEvent {
    public Job {
      Objects.requireNonNull(id, "id");
      Objects.requireNonNull(event, "event");
    }
  }

  /**
   * Events were missed and can no longer be replayed (the server restarted or its buffer moved on):
   * refetch the jobs you track.
   */
  record Reset(String id) implements ServerEvent {
    public Reset {
      Objects.requireNonNull(id, "id");
    }
  }
}
