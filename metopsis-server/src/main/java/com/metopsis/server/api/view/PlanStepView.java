package com.metopsis.server.api.view;

import java.util.List;
import java.util.Objects;

/**
 * One step of a packaging plan; with its job file key, {@code <job>/<id>}, it is also a {@link
 * JobNodeView}.
 *
 * @param kind {@code video}, {@code audio}, {@code subtitles} (encodes), {@code playlist} (a file
 *     written), or {@code master} (the master written or merged into)
 * @param dependsOn ids of the steps it waits for, within the plan
 */
public record PlanStepView(String id, String kind, String description, List<String> dependsOn) {

  public PlanStepView {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(description, "description");
    dependsOn = List.copyOf(dependsOn);
  }
}
