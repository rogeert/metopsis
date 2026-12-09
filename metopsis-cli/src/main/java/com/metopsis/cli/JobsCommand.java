package com.metopsis.cli;

import com.metopsis.api.CancellationView;
import com.metopsis.api.JobState;
import com.metopsis.api.JobView;
import com.metopsis.api.LogLineView;
import com.metopsis.api.SubmissionView;
import com.metopsis.client.EventStream;
import com.metopsis.client.JobFilter;
import com.metopsis.client.MetopsisClient;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

@Command(
    name = "jobs",
    mixinStandardHelpOptions = true,
    description = "Jobs on a Metopsis server.",
    subcommands = {
      JobsCommand.ListJobs.class,
      JobsCommand.GetJob.class,
      JobsCommand.Submit.class,
      JobsCommand.Cancel.class,
      JobsCommand.Retry.class,
      JobsCommand.Logs.class
    },
    footer = {"", "The server comes from --server, --context, $METOPSIS_SERVER or the current context (see 'metopsis config')."})
final class JobsCommand implements Callable<Integer> {

  @Override
  public Integer call() {
    new CommandLine(this).usage(System.err);
    return ExitCodes.INVALID;
  }

  private static JobView find(MetopsisClient client, String id) throws InterruptedException {
    return client.job(id).orElseThrow(() -> new CliProblem(ExitCodes.INVALID, "no job " + id + " on " + client.server()));
  }

  @Command(name = "list", mixinStandardHelpOptions = true, description = "List jobs, newest first.")
  static final class ListJobs extends RemoteCommand {

    @Option(names = "--status", split = ",", paramLabel = "STATUS", description = "Only these statuses: ${COMPLETION-CANDIDATES}")
    List<JobState> statuses = new ArrayList<>();

    @Option(names = "--group", paramLabel = "GROUP", description = "Only this group")
    String group;

    @Option(names = "--label", paramLabel = "KEY=VALUE", description = "Only jobs with this label (repeatable)")
    Map<String, String> labels = new LinkedHashMap<>();

    @Option(names = "--limit", paramLabel = "N", description = "At most N jobs, 1 to 1000 (default ${DEFAULT-VALUE})")
    int limit = JobFilter.DEFAULT_LIMIT;

    @Option(names = "--before", paramLabel = "ID", description = "Only jobs older than this job: the last ID of the previous page")
    String before;

    @Override
    int run(MetopsisClient client) throws InterruptedException {
      if (limit < 1 || limit > 1000) {
        throw new CliProblem(ExitCodes.INVALID, "--limit must be between 1 and 1000");
      }
      JobFilter filter = JobFilter.all().withLimit(limit).withGroup(group).withBefore(before);
      if (!statuses.isEmpty()) {
        filter = filter.withStatuses(EnumSet.copyOf(statuses));
      }
      for (Map.Entry<String, String> l : labels.entrySet()) {
        filter = filter.withLabel(l.getKey(), l.getValue());
      }
      List<JobView> jobs = client.jobs(filter);
      if (structured()) {
        output.print(jobs, out);
      } else {
        JobFormat.table(jobs, clock.instant(), out);
      }
      return ExitCodes.OK;
    }
  }

  @Command(name = "get", mixinStandardHelpOptions = true, description = "Show one job.")
  static final class GetJob extends RemoteCommand {

    @Parameters(paramLabel = "ID")
    String id;

    @Override
    int run(MetopsisClient client) throws InterruptedException {
      JobView job = find(client, id);
      if (structured()) {
        output.print(job, out);
      } else {
        JobFormat.details(job, out);
      }
      return ExitCodes.OK;
    }
  }

  @Command(
      name = "submit",
      mixinStandardHelpOptions = true,
      description = {
        "Submit a job file to the server.",
        "Relative paths in the file resolve on the server (its jobs directory), not here; the server's environment variables are not readable."
      })
  static final class Submit extends RemoteCommand {

    @Option(names = {"-f", "--file"}, required = true, paramLabel = "FILE", description = "Job file (YAML or JSON); - reads stdin")
    String file;

    @Option(names = "--set", paramLabel = "NAME=VALUE", description = "Set or override a variable (repeatable)")
    Map<String, String> variables = new LinkedHashMap<>();

    @Option(names = "--wait", description = "Follow the jobs until they finish; exit 1 unless all succeed")
    boolean waitForJobs;

    @Option(names = "--dry-run", description = "Validate and plan on the server; submit nothing")
    boolean dryRun;

    InputStream stdin = System.in;

    @Override
    int run(MetopsisClient client) throws InterruptedException {
      if (dryRun && waitForJobs) {
        throw new CliProblem(ExitCodes.INVALID, "--dry-run and --wait exclude each other");
      }
      String text = read();
      if (dryRun) {
        var validation = client.validate(text, variables);
        if (structured()) {
          output.print(validation, out);
        } else {
          JobFormat.validation(validation, Glyphs.forStream(out), out);
          out.println("Valid; nothing submitted.");
        }
        return ExitCodes.OK;
      }
      if (!waitForJobs) {
        SubmissionView submission = client.submit(text, variables);
        print(submission);
        return ExitCodes.OK;
      }
      try (EventStream events = client.events(Optional.empty())) {
        JobWaiter.awaitConnected(events);
        SubmissionView submission = client.submit(text, variables);
        print(submission);
        PrintStream log = structured() ? err : out;
        List<JobView> done = new JobWaiter(client, log).await(events, submission.jobs());
        if (structured()) {
          output.print(done, out);
        }
        log.println(JobWaiter.summary(done));
        return JobWaiter.allSucceeded(done) ? ExitCodes.OK : ExitCodes.JOBS_FAILED;
      }
    }

    private void print(SubmissionView submission) {
      if (structured()) {
        if (!waitForJobs) {
          output.print(submission, out);
        }
        submission.warnings().forEach(w -> err.println("warning: " + w));
        return;
      }
      out.println("Submitted " + submission.jobs().size() + " job(s)" + (submission.group() == null ? "" : " in group " + submission.group()) + ":");
      Table table = new Table("ID", "NAME", "STATUS");
      submission.jobs().forEach(j -> table.add(j.id(), j.name(), j.status().toString()));
      table.print(out);
      submission.warnings().forEach(w -> out.println("warning: " + w));
    }

    private String read() {
      try {
        return file.equals("-") ? new String(stdin.readAllBytes(), StandardCharsets.UTF_8) : Files.readString(Path.of(file));
      } catch (IOException e) {
        throw new CliProblem(ExitCodes.ENVIRONMENT, "cannot read " + file + ": " + e.getMessage());
      }
    }
  }

  @Command(name = "cancel", mixinStandardHelpOptions = true, description = "Cancel a job, or every unfinished job of a group.")
  static final class Cancel extends RemoteCommand {

    @Parameters(arity = "0..1", paramLabel = "ID")
    String id;

    @Option(names = "--group", paramLabel = "GROUP", description = "Cancel the group's unfinished jobs instead")
    String group;

    @Override
    int run(MetopsisClient client) throws InterruptedException {
      if ((id == null) == (group == null)) {
        throw new CliProblem(ExitCodes.INVALID, "give a job ID or --group GROUP (one of them)");
      }
      if (group != null) {
        int cancelled = client.cancelGroup(group);
        if (structured()) {
          output.print(new CancellationView(cancelled), out);
        } else {
          out.println("Cancelled " + cancelled + " job(s) in group " + group + ".");
        }
        return ExitCodes.OK;
      }
      JobView job = client.cancel(id);
      if (structured()) {
        output.print(job, out);
      } else if (job.status() == JobState.CANCELLED) {
        out.println("Cancelled " + job.name() + " (" + job.id() + ").");
      } else {
        out.println("Cancelling " + job.name() + " (" + job.id() + "): it stops shortly.");
      }
      return ExitCodes.OK;
    }
  }

  @Command(name = "retry", mixinStandardHelpOptions = true, description = "Submit a copy of a finished job (same spec and group).")
  static final class Retry extends RemoteCommand {

    @Parameters(paramLabel = "ID")
    String id;

    @Option(names = "--wait", description = "Follow the copy until it finishes; exit 1 unless it succeeds")
    boolean waitForJob;

    @Override
    int run(MetopsisClient client) throws InterruptedException {
      if (!waitForJob) {
        report(client.retry(id));
        return ExitCodes.OK;
      }
      try (EventStream events = client.events(Optional.empty())) {
        JobWaiter.awaitConnected(events);
        JobView copy = client.retry(id);
        report(copy);
        PrintStream log = structured() ? err : out;
        List<JobView> done = new JobWaiter(client, log).await(events, List.of(copy));
        if (structured()) {
          output.print(done.getFirst(), out);
        }
        return JobWaiter.allSucceeded(done) ? ExitCodes.OK : ExitCodes.JOBS_FAILED;
      }
    }

    private void report(JobView copy) {
      if (!structured()) {
        out.println("Resubmitted " + copy.name() + " as " + copy.id() + ".");
      } else if (!waitForJob) {
        output.print(copy, out);
      }
    }
  }

  @Command(name = "logs", mixinStandardHelpOptions = true, description = "Print a job's log: its FFmpeg command, then FFmpeg's output.")
  static final class Logs extends RemoteCommand {

    @Parameters(paramLabel = "ID")
    String id;

    @Option(names = {"-f", "--follow"}, description = "Keep printing new lines until the job finishes")
    boolean follow;

    Duration pollInterval = Duration.ofSeconds(1);

    /** FFmpeg's lines stay as they are; other sources get their short logger name in front. */
    static String text(LogLineView line) {
      String logger = line.logger();
      if (logger.isEmpty() || logger.equals("com.metopsis.ffmpeg")) {
        return line.message();
      }
      return "[" + logger.substring(logger.lastIndexOf('.') + 1) + "] " + line.message();
    }

    @Override
    int run(MetopsisClient client) throws InterruptedException {
      if (follow && structured()) {
        throw new CliProblem(ExitCodes.INVALID, "--follow prints text; drop -o");
      }
      // the log has no stream of its own: poll it, reading the status first, so that the
      // fetch after the job finished is complete
      JobView job = find(client, id);
      long after = 0;
      int attempt = 0;
      while (true) {
        List<LogLineView> lines = client.log(id, after);
        if (structured()) {
          output.print(lines, out);
          return ExitCodes.OK;
        }
        for (LogLineView line : lines) {
          if (line.attempt() != attempt) {
            if (attempt != 0 || line.attempt() > 1) {
              out.println("--- attempt " + line.attempt() + " ---");
            }
            attempt = line.attempt();
          }
          out.println(text(line));
          after = line.sequence();
        }
        if (!follow || job.status().isTerminal()) {
          return ExitCodes.OK;
        }
        Thread.sleep(pollInterval);
        job = find(client, id);
      }
    }
  }
}
