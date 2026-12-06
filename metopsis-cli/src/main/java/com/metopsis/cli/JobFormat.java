package com.metopsis.cli;

import com.metopsis.api.JobNodeView;
import com.metopsis.api.JobState;
import com.metopsis.api.JobView;
import com.metopsis.api.PlanView;
import com.metopsis.api.ValidationView;
import com.metopsis.api.VideoRenditionView;
import java.io.PrintStream;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** How jobs read in tables and messages. */
final class JobFormat {

  private JobFormat() {}

  static void table(List<JobView> jobs, Instant now, PrintStream out) {
    if (jobs.isEmpty()) {
      out.println("No jobs.");
      return;
    }
    Table table = new Table("ID", "NAME", "GROUP", "STATUS", "PROGRESS", "UPDATED");
    for (JobView j : jobs) {
      table.add(j.id(), j.name(), orDash(j.group()), status(j), progress(j), age(j.updatedAt(), now));
    }
    table.print(out);
  }

  static void details(JobView j, PrintStream out) {
    Table t = new Table("ID", j.id());
    t.add("Name", j.name());
    t.add("Group", orDash(j.group()));
    t.add("Status", status(j));
    t.add("Attempt", j.attempt() + "/" + j.maxAttempts());
    t.add("Pool", j.pool() + (j.priority() == 0 ? "" : "  (priority " + j.priority() + ")"));
    t.add("Labels", j.labels().isEmpty() ? "-" : j.labels().entrySet().stream().sorted(Map.Entry.comparingByKey()).map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(", ")));
    t.add("Depends on", j.dependsOn().isEmpty() ? "-" : String.join(", ", j.dependsOn()));
    t.add("Created", j.createdAt().toString());
    t.add("Started", orDash(j.startedAt()));
    t.add("Finished", orDash(j.finishedAt()));
    if (j.startedAt() != null && j.finishedAt() != null) {
      t.add("Took", Durations.clock(Duration.between(j.startedAt(), j.finishedAt())));
    }
    t.add("Worker", orDash(j.worker()));
    if (j.progress() != null) {
      t.add("Progress", progress(j) + (j.progress().detail() == null ? "" : "  " + j.progress().detail()));
    }
    if (j.error() != null) {
      t.add("Error", j.error());
    }
    t.add("Task", task(j));
    t.print(out);
  }

  /** The FFmpeg command line for {@code ffmpeg} tasks, otherwise the task type. */
  static String task(JobView j) {
    if (j.task().payload().get("arguments") instanceof List<?> args) {
      return j.task().type() + " " + args.stream().map(String::valueOf).map(JobFormat::quote).collect(Collectors.joining(" "));
    }
    return j.task().type();
  }

  /** What a job file would run, as the local {@code validate} prints it. */
  static void validation(ValidationView v, Glyphs glyphs, PrintStream out) {
    for (PlanView p : v.plans()) {
      String settings = p.hardware() == null ? p.strategy() : p.hardware() + ", " + p.codec() + ", " + p.strategy();
      String into = "merge".equals(p.master()) ? " (adds to the package's master)" : "";
      out.println(p.type() + " " + p.key() + ": " + p.source() + " " + glyphs.arrow() + " " + p.output() + into + "  (" + settings + ")");
      for (VideoRenditionView r : p.video()) {
        out.printf(Locale.ROOT, "    %-9s %5dx%-5d %6d kbps  peak %6d  %s%n", r.name(), r.width(), r.height(), r.bitrateKbps(), r.maxRateKbps(), r.codecs());
      }
      p.audio().forEach(a -> out.println("    " + a));
      p.subtitles().forEach(s -> out.println("    " + s));
      p.warnings().forEach(w -> out.println("    ! " + w));
    }
    out.println(v.jobs().size() + " job(s)" + (v.group() == null ? "" : " in group " + v.group()) + ", pools " + v.pools() + ":");
    for (JobNodeView n : v.jobs()) {
      out.println("  " + n.key() + "  [" + n.pool() + "]" + (n.dependsOn().isEmpty() ? "" : "  after " + String.join(", ", n.dependsOn())));
    }
  }

  static String status(JobView j) {
    if (j.cancelRequested() && !j.status().isTerminal()) {
      return j.status() + " (cancelling)";
    }
    return j.status().toString();
  }

  static String progress(JobView j) {
    if (j.status() == JobState.SUCCEEDED) {
      return "100%";
    }
    if (j.progress() == null || j.progress().percent() == null) {
      return "-";
    }
    return String.format(Locale.ROOT, "%.0f%%", j.progress().percent());
  }

  /** {@code 45s}, {@code 12m}, {@code 3h}, {@code 2d}: how long ago. */
  static String age(Instant at, Instant now) {
    Duration d = Duration.between(at, now);
    if (d.isNegative() || d.toSeconds() < 60) {
      return Math.max(0, d.toSeconds()) + "s";
    }
    if (d.toMinutes() < 60) {
      return d.toMinutes() + "m";
    }
    if (d.toHours() < 48) {
      return d.toHours() + "h";
    }
    return d.toDays() + "d";
  }

  private static String quote(String arg) {
    return arg.isEmpty() || arg.chars().anyMatch(c -> Character.isWhitespace(c) || c == '"' || c == '\'') ? "'" + arg.replace("'", "'\\''") + "'" : arg;
  }

  private static String orDash(Object value) {
    return value == null ? "-" : value.toString();
  }
}
