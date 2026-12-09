package com.metopsis.engine.jobfile;

import com.metopsis.core.media.packaging.HlsPlan;
import com.metopsis.engine.JobGraph;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobSpec;
import com.metopsis.engine.hls.HlsJobs;
import com.metopsis.engine.jobfile.JobFile.JobDefinition;
import com.metopsis.engine.task.FFmpegTask;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Collects the compiled jobs of a file and builds the graph. A planned job becomes one node per
 * step, keyed {@code <id>/<step>}: the job's dependencies attach to the steps that start the plan
 * (its entries), and the jobs depending on it wait for its {@code master} step (its exit).
 */
final class GraphAssembly {

  private record PendingNode(JobDefinition owner, String key, JobSpec spec, List<String> internalDependencies, boolean entry) {}

  private final List<PendingNode> pending = new ArrayList<>();
  private final Map<String, String> exits = new HashMap<>();

  void add(JobDefinition job, TaskCompiler.Compiled compiled) {
    switch (compiled) {
      case TaskCompiler.Compiled.Planned p -> addPlan(job, p.plan());
      case TaskCompiler.Compiled.Single s -> addSingle(job, s.task());
    }
  }

  private void addPlan(JobDefinition job, HlsPlan plan) {
    HlsJobs.Options options = HlsJobs.Options.defaults().withPriority(job.priority()).withRetry(job.retry());
    if (job.pool().isPresent()) {
      options = options.withVideoPool(job.pool().get());
    }
    if (job.timeout().isPresent()) {
      options = options.withTimeout(job.timeout().get());
    }
    for (Map.Entry<String, String> label : job.labels().entrySet()) {
      options = options.withLabel(label.getKey(), label.getValue());
    }
    JobGraph sub = HlsJobs.graph(plan, job.id(), options);
    for (JobGraph.Node node : sub.nodes()) {
      String key = job.id() + "/" + node.key();
      List<String> deps = node.dependsOn().stream().map(d -> job.id() + "/" + d).toList();
      boolean entry = node.dependsOn().isEmpty();
      JobSpec spec = node.spec().withLabel(JobFileCompiler.KEY_LABEL, key).withLabel(JobFileCompiler.TYPE_LABEL, job.task().type());
      JobSpec named = new JobSpec(
          job.name() + " · " + node.key(), spec.payload(), spec.priority(), spec.pool(), spec.retry(), spec.timeout(), spec.labels(), spec.startAt());
      pending.add(new PendingNode(job, key, named, deps, entry));
    }
    exits.put(job.id(), job.id() + "/master");
  }

  private void addSingle(JobDefinition job, FFmpegTask task) {
    JobSpec spec =
        JobSpec.of(job.name(), task)
            .withPriority(job.priority())
            .withPool(job.pool().orElse(JobSpec.DEFAULT_POOL))
            .withRetry(job.retry());
    if (job.timeout().isPresent()) {
      spec = spec.withTimeout(job.timeout().get());
    }
    for (Map.Entry<String, String> label : job.labels().entrySet()) {
      spec = spec.withLabel(label.getKey(), label.getValue());
    }
    // after the file's labels: job and type are what the UI and the API rely on
    spec = spec.withLabel(JobFileCompiler.KEY_LABEL, job.id()).withLabel(JobFileCompiler.TYPE_LABEL, job.task().type());
    pending.add(new PendingNode(job, job.id(), spec, List.of(), true));
    exits.put(job.id(), job.id());
  }

  /**
   * @param externals by job id, the jobs of earlier batches it waits for: its entry steps wait, so
   *     all of it does
   * @throws IllegalArgumentException if the graph is not valid (a cycle)
   */
  JobGraph build(Optional<String> group, Map<String, Set<JobId>> externals) {
    JobGraph.Builder builder = group.map(JobGraph::builder).orElseGet(JobGraph::builder);
    for (PendingNode node : pending) {
      List<String> deps = new ArrayList<>(node.internalDependencies());
      if (node.entry()) {
        node.owner().dependsOn().forEach(d -> deps.add(exits.get(d)));
      }
      Set<JobId> external = node.entry() ? externals.getOrDefault(node.owner().id(), Set.of()) : Set.of();
      JobSpec spec = node.owner().startAt().map(node.spec()::withStartAt).orElse(node.spec());
      builder.add(new JobGraph.Node(node.key(), spec, Set.copyOf(deps), external));
    }
    return builder.build();
  }
}
