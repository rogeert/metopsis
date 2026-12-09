package com.metopsis.server.api.view;

import java.util.List;

/**
 * The jobs created by a submission, in dependency order.
 *
 * @param group null if the job file has no group
 * @param warnings planning warnings (e.g. bitmap subtitles skipped)
 */
public record SubmissionView(@Nullable String group, List<JobView> jobs, List<String> warnings) {

  public SubmissionView {
    jobs = List.copyOf(jobs);
    warnings = List.copyOf(warnings);
  }
}
