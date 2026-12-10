package com.metopsis.engine;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Jobs submitted together, with dependencies between them expressed by local keys:
 *
 * <pre>{@code
 * JobGraph graph = JobGraph.builder("title-4335")
 *     .add("video", videoSpec)
 *     .add("audio", audioSpec)
 *     .add("master", masterSpec, "video", "audio")
 *     .build();
 * }</pre>
 *
 * {@link Builder#build()} rejects unknown keys and cycles; nodes are kept in a topological order.
 */
public record JobGraph(Optional<String> group, List<Node> nodes) {

  public JobGraph {
    Objects.requireNonNull(group);
    nodes = List.copyOf(nodes);
  }

  /**
   * @param key unique within the graph
   * @param dependsOn keys of nodes in the same graph
   * @param external ids of jobs submitted earlier
   */
  public record Node(String key, JobSpec spec, Set<String> dependsOn, Set<JobId> external) {
    public Node {
      Objects.requireNonNull(key);
      Objects.requireNonNull(spec);
      dependsOn = Set.copyOf(dependsOn);
      external = Set.copyOf(external);
    }
  }

  public static Builder builder() {
    return new Builder(Optional.empty());
  }

  public static Builder builder(String group) {
    return new Builder(Optional.of(group));
  }

  /** A graph of one job. */
  public static JobGraph single(JobSpec spec) {
    return builder().add("job", spec).build();
  }

  public static final class Builder {
    private final Optional<String> group;
    private final Map<String, Node> nodes = new LinkedHashMap<>();

    private Builder(Optional<String> group) {
      this.group = group;
    }

    public Builder add(String key, JobSpec spec, String... dependsOn) {
      return add(new Node(key, spec, Set.copyOf(Arrays.asList(dependsOn)), Set.of()));
    }

    public Builder addAfter(String key, JobSpec spec, Set<JobId> externalDependencies) {
      return add(new Node(key, spec, Set.of(), externalDependencies));
    }

    public Builder add(Node node) {
      if (nodes.putIfAbsent(node.key(), node) != null) {
        throw new IllegalArgumentException("Duplicate key '" + node.key() + "'");
      }
      return this;
    }

    public JobGraph build() {
      if (nodes.isEmpty()) {
        throw new IllegalArgumentException("A job graph needs at least one job");
      }
      for (Node n : nodes.values()) {
        for (String dep : n.dependsOn()) {
          if (!nodes.containsKey(dep)) {
            throw new IllegalArgumentException("'" + n.key() + "' depends on unknown key '" + dep + "'");
          }
        }
      }
      return new JobGraph(group, topologicalOrder());
    }

    /** Kahn's algorithm; any node left over is part of a cycle. */
    private List<Node> topologicalOrder() {
      Map<String, Integer> inDegree = new HashMap<>();
      Map<String, List<String>> dependents = new HashMap<>();
      nodes.values().forEach(n -> {
        inDegree.put(n.key(), n.dependsOn().size());
        n.dependsOn().forEach(d -> dependents.computeIfAbsent(d, k -> new ArrayList<>()).add(n.key()));
      });
      Deque<String> ready = new ArrayDeque<>();
      nodes.keySet().stream().filter(k -> inDegree.get(k) == 0).forEach(ready::add);
      List<Node> ordered = new ArrayList<>();
      while (!ready.isEmpty()) {
        String key = ready.poll();
        ordered.add(nodes.get(key));
        for (String dependent : dependents.getOrDefault(key, List.of())) {
          if (inDegree.merge(dependent, -1, Integer::sum) == 0) {
            ready.add(dependent);
          }
        }
      }
      if (ordered.size() != nodes.size()) {
        List<String> cyclic = nodes.keySet().stream().filter(k -> inDegree.get(k) > 0).toList();
        throw new IllegalArgumentException("Dependency cycle among " + cyclic);
      }
      return ordered;
    }
  }
}
