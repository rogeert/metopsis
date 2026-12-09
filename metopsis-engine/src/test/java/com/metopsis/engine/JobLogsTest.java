package com.metopsis.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.metopsis.core.command.LogLevel;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class JobLogsTest {

  private static final Instant T = Instant.parse("2026-12-06T10:00:00Z");
  private static final long SEQ = 1L << 32;

  @Test
  void keepsTheLastLinesPerJobWithStableSequences() {
    JobLogs logs = new JobLogs(2, 10);
    JobId id = JobId.random();
    for (int i = 1; i <= 4; i++) {
      logs.append(id, 1, 1, T, LogLevel.INFO, "t", "line " + i);
    }
    assertEquals(List.of(SEQ + 3, SEQ + 4), logs.after(id, 0).stream().map(JobLogLine::sequence).toList());
    assertEquals(List.of("line 4"), logs.after(id, SEQ + 3).stream().map(JobLogLine::message).toList());
  }

  @Test
  void evictsTheLeastRecentlyWrittenJob() {
    JobLogs logs = new JobLogs(10, 2);
    JobId a = JobId.random();
    JobId b = JobId.random();
    JobId c = JobId.random();
    logs.append(a, 1, 1, T, LogLevel.INFO, "t", "a");
    logs.append(b, 1, 1, T, LogLevel.INFO, "t", "b");
    logs.append(a, 1, 1, T, LogLevel.INFO, "t", "a again"); // a is now more recent than b
    logs.append(c, 1, 1, T, LogLevel.INFO, "t", "c");
    assertEquals(2, logs.after(a, 0).size());
    assertEquals(List.of(), logs.after(b, 0));
    assertEquals(1, logs.after(c, 0).size());
  }

  @Test
  void readingALogDoesNotKeepItsJobAlive() {
    JobLogs logs = new JobLogs(10, 2);
    JobId old = JobId.random();
    JobId running = JobId.random();
    logs.append(old, 1, 1, T, LogLevel.INFO, "t", "old");
    logs.append(running, 1, 1, T, LogLevel.INFO, "t", "running");
    logs.after(old, 0); // a UI polling the old job's log
    logs.append(JobId.random(), 1, 1, T, LogLevel.INFO, "t", "new");
    assertEquals(List.of(), logs.after(old, 0));
    assertEquals(1, logs.after(running, 0).size());
  }

  @Test
  void sequencesFollowTheClaimVersionAndCountPerJob() {
    JobLogs logs = new JobLogs(10, 10);
    JobId id = JobId.random();
    JobLogLine a = logs.append(id, 1, 1, T, LogLevel.INFO, "t", "first");
    JobLogLine b = logs.append(id, 1, 1, T, LogLevel.INFO, "t", "second");
    JobLogLine c = logs.append(id, 2, 5, T, LogLevel.INFO, "t", "retry");
    assertEquals(List.of(SEQ + 1, SEQ + 2, 5 * SEQ + 3), List.of(a.sequence(), b.sequence(), c.sequence()));
    assertEquals("t", c.logger());
  }
}
