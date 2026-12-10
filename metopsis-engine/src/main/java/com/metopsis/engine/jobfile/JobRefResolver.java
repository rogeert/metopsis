package com.metopsis.engine.jobfile;

import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobQuery;
import com.metopsis.engine.jobfile.JobFile.After;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Finds the job an {@code after:} entry of a job file names: a job of an earlier submission, which
 * the compiled jobs then wait for.
 */
@FunctionalInterface
public interface JobRefResolver {

  /**
   * @throws IllegalArgumentException saying why the job cannot be found; it becomes a problem of
   *     the file at the entry
   */
  JobId resolve(After after);

  /** Without an engine (validating a file alone): every entry is a problem. */
  static JobRefResolver none() {
    return after -> {
      throw new IllegalArgumentException("jobs of other batches are found when the file is submitted to a server");
    };
  }

  /**
   * The engine's jobs. A job of a file is found by its group and its id in the file; a package job
   * by its exit step ({@code <id>/master}), which is done when the whole package is. A group
   * submitted several times (the same name) means its newest submission.
   */
  static JobRefResolver of(JobEngine engine) {
    Objects.requireNonNull(engine, "engine");
    return after ->
        switch (after) {
          case After.ById byId -> {
            JobId id;
            try {
              id = JobId.parse(byId.id());
            } catch (IllegalArgumentException e) {
              throw new IllegalArgumentException("'" + byId.id() + "' is not a job id");
            }
            yield engine.find(id).map(Job::id).orElseThrow(() -> new IllegalArgumentException("no job " + byId.id()));
          }
          case After.ByKey key -> {
            List<Job> group = engine.query(JobQuery.all().withGroup(key.group()).withLimit(10_000));
            if (group.isEmpty()) {
              throw new IllegalArgumentException("no batch '" + key.group() + "'");
            }
            yield group.stream()
                .filter(j -> {
                  String k = j.spec().labels().get(JobFileCompiler.KEY_LABEL);
                  return key.job().equals(k) || (key.job() + "/master").equals(k);
                })
                .max(Comparator.comparing(Job::createdAt))
                .map(Job::id)
                .orElseThrow(() -> new IllegalArgumentException(
                    "batch '" + key.group() + "' has no job '" + key.job() + "'; its jobs: "
                        + String.join(", ", group.stream().map(j -> j.spec().labels().getOrDefault(JobFileCompiler.KEY_LABEL, j.spec().name()))
                            .map(k -> k.endsWith("/master") ? k.substring(0, k.length() - "/master".length()) : k)
                            .filter(k -> !k.contains("/")).distinct().sorted().toList())));
          }
        };
  }
}
