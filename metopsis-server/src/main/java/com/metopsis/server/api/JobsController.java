package com.metopsis.server.api;

import com.metopsis.server.api.view.CancellationView;
import com.metopsis.server.api.view.JobState;
import com.metopsis.server.api.view.JobView;
import com.metopsis.server.api.view.LogLineView;
import com.metopsis.server.api.view.PoolView;
import com.metopsis.server.api.view.SubmissionView;
import com.metopsis.server.api.view.ValidationView;
import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobCursor;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobQuery;
import com.metopsis.engine.JobStatus;
import com.metopsis.engine.jobfile.JobFileCompiler;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Jobs, groups and pools. Mutations are POSTs on resources or {@code :action} sub-resources; job
 * files are accepted as YAML or JSON (YAML is a superset of JSON, one parser handles both).
 */
@RestController
@RequestMapping(path = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
public class JobsController {

  static final String YAML = "application/yaml";

  private final JobEngine engine;
  private final JobFiles jobFiles;
  private final JobViews views;

  public JobsController(JobEngine engine, JobFiles jobFiles, JobViews views) {
    this.engine = engine;
    this.jobFiles = jobFiles;
    this.views = views;
  }

  /**
   * Newest first.
   *
   * @param label {@code key=value}; repeat to require several
   * @param before a job id: only jobs after it in this listing, to page through the history (pass the
   *     last id of the previous page). A job that does not exist (any more, e.g. purged) is a 400:
   *     start again from the newest
   */
  @GetMapping("/jobs")
  public List<JobView> list(
      @RequestParam(required = false) List<JobState> status,
      @RequestParam(required = false) String group,
      @RequestParam(required = false) List<String> label,
      @RequestParam(required = false) String before,
      @RequestParam(defaultValue = "100") @Min(1) @Max(1000) int limit) {
    JobQuery query = JobQuery.all().withLimit(limit);
    if (status != null && !status.isEmpty()) {
      query = query.withStatuses(status.stream().map(JobViews::status).collect(Collectors.toCollection(() -> EnumSet.noneOf(JobStatus.class))));
    }
    if (group != null) {
      query = query.withGroup(group);
    }
    for (Map.Entry<String, String> l : pairs(label, "label").entrySet()) {
      query = query.withLabel(l.getKey(), l.getValue());
    }
    if (before != null) {
      query = query.withBefore(cursor(before));
    }
    return engine.query(query).stream().map(views::job).toList();
  }

  @GetMapping("/jobs/{id}")
  public JobView get(@PathVariable String id) {
    return views.job(find(id));
  }

  /**
   * Submits a job file.
   *
   * @param var {@code name=value}; sets or overrides a variable of the job file (repeatable)
   */
  @PostMapping(path = "/jobs", consumes = {YAML, MediaType.APPLICATION_JSON_VALUE})
  @ResponseStatus(HttpStatus.CREATED)
  public SubmissionView submit(@RequestBody String jobFile, @RequestParam(required = false) List<String> var)
      throws InterruptedException {
    JobFileCompiler.Compilation compilation = jobFiles.compile(jobFile, pairs(var, "var"));
    List<Job> jobs = engine.submit(compilation.graph());
    return views.submission(compilation, jobs);
  }

  /** Parses, probes and plans a job file without submitting anything. */
  @PostMapping(path = "/jobs:validate", consumes = {YAML, MediaType.APPLICATION_JSON_VALUE})
  public ValidationView validate(@RequestBody String jobFile, @RequestParam(required = false) List<String> var)
      throws InterruptedException {
    return JobViews.validation(jobFiles.compile(jobFile, pairs(var, "var")));
  }

  /** Waiting and queued jobs are cancelled at once; a running job stops shortly (FFmpeg finalizes its output). */
  @PostMapping("/jobs/{id}/cancel")
  public JobView cancel(@PathVariable String id) {
    Job job = find(id);
    if (!engine.cancel(job.id())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Job " + id + " has already finished");
    }
    return views.job(find(id));
  }

  /** Submits a copy of a finished job (same spec and group, no dependencies) and returns it. */
  @PostMapping("/jobs/{id}/retry")
  @ResponseStatus(HttpStatus.CREATED)
  public JobView retry(@PathVariable String id) {
    Job job = find(id);
    if (!job.status().isTerminal()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Job " + id + " is " + job.status() + "; only finished jobs can be retried");
    }
    return views.job(engine.resubmit(job.id()));
  }

  /**
   * The job's log: lines persisted by any server (when {@code metopsis.logs.persist} is on, filtered by
   * {@code metopsis.logs.levels}) and this server's own tail, which keeps everything (its FFmpeg
   * command first).
   *
   * @param after only lines with a greater sequence; 0 for all
   */
  @GetMapping("/jobs/{id}/log")
  public List<LogLineView> log(@PathVariable String id, @RequestParam(defaultValue = "0") @Min(0) long after) {
    Job job = find(id);
    return engine.log(job.id(), after).stream().map(JobViews::logLine).toList();
  }

  @PostMapping("/groups/{group}/cancel")
  public CancellationView cancelGroup(@PathVariable String group) {
    return new CancellationView(engine.cancelGroup(group));
  }

  @GetMapping("/pools")
  public List<PoolView> pools() {
    return engine.pools().stream().map(JobViews::pool).toList();
  }

  private Job find(String id) {
    JobId jobId;
    try {
      jobId = JobId.parse(id);
    } catch (IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Not a job id: " + id);
    }
    return engine.find(jobId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No job " + id));
  }

  private JobCursor cursor(String before) {
    JobId id;
    try {
      id = JobId.parse(before);
    } catch (IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "before is not a job id: " + before);
    }
    return engine.find(id).map(JobCursor::of).orElseThrow(() -> new ResponseStatusException(
        HttpStatus.BAD_REQUEST, "Unknown job " + before + " (it may have been purged): start again from the newest"));
  }

  private static Map<String, String> pairs(List<String> values, String parameter) {
    Map<String, String> pairs = new LinkedHashMap<>();
    if (values != null) {
      for (String value : values) {
        int eq = value.indexOf('=');
        if (eq < 1) {
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, parameter + " must be name=value, got '" + value + "'");
        }
        pairs.put(value.substring(0, eq), value.substring(eq + 1));
      }
    }
    return pairs;
  }
}
