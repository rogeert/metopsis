package com.metopsis.server.api.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ViewsTest {

  @Test
  void viewsAreImmutableSnapshots() {
    List<String> deps = new ArrayList<>(List.of("a"));
    JobView view =
        new JobView("id", null, "n", JobState.QUEUED, 50, "default", Map.of(), 0, 1, deps, false, Instant.EPOCH,
            Instant.EPOCH, null, null, null, null, null, null, null, null, new TaskView("ffmpeg", Map.of()), 1);
    deps.add("b");
    assertEquals(List.of("a"), view.dependsOn());
    assertThrows(UnsupportedOperationException.class, () -> view.dependsOn().add("c"));
  }

  @Test
  void requiredFieldsAreChecked() {
    assertThrows(NullPointerException.class, () -> new TaskView(null, Map.of()));
    assertThrows(NullPointerException.class, () -> new ProblemView("p", null));
  }

  @Test
  void terminalStates() {
    assertTrue(JobState.SKIPPED.isTerminal());
    assertFalse(JobState.RUNNING.isTerminal());
  }
}
