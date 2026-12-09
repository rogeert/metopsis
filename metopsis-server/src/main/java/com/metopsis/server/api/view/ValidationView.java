package com.metopsis.server.api.view;

import java.util.List;

/**
 * What a job file would run, without submitting it.
 *
 * @param group null if the job file has no group
 * @param plans one per {@code hls} job
 * @param jobs every job that would be created, in dependency order
 * @param pools pools the jobs use, sorted
 */
public record ValidationView(@Nullable String group, List<PlanView> plans, List<JobNodeView> jobs, List<String> pools) {

  public ValidationView {
    plans = List.copyOf(plans);
    jobs = List.copyOf(jobs);
    pools = List.copyOf(pools);
  }
}
