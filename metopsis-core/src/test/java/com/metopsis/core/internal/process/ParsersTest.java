package com.metopsis.core.internal.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.command.LogLevel;
import com.metopsis.core.execution.LogLine;
import com.metopsis.core.execution.Progress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ParsersTest {

  @Test
  void parsesProgressBlocksIncludingUnknownValues() {
    List<Progress> reports = new ArrayList<>();
    ProgressParser parser = new ProgressParser(reports::add);
    """
    frame=0
    fps=0.00
    stream_0_0_q=-0.0
    bitrate=N/A
    total_size=0
    out_time_us=N/A
    out_time_ms=N/A
    out_time=N/A
    dup_frames=0
    drop_frames=0
    speed=N/A
    progress=continue
    frame=250
    fps=123.45
    bitrate= 812.3kbits/s
    total_size=1015808
    out_time_us=10000000
    out_time=00:00:10.000000
    dup_frames=1
    drop_frames=2
    speed=4.94x
    progress=end
    """
        .lines()
        .forEach(parser::accept);

    assertEquals(2, reports.size());
    Progress first = reports.get(0);
    assertEquals(Duration.ZERO, first.outTime());
    assertTrue(first.bitrateKbps().isEmpty());
    assertTrue(first.speed().isEmpty());
    assertFalse(first.finished());

    Progress last = reports.get(1);
    assertEquals(250, last.frame());
    assertEquals(123.45, last.fps(), 1e-9);
    assertEquals(Duration.ofSeconds(10), last.outTime());
    assertEquals(1015808, last.totalSizeBytes());
    assertEquals(812.3, last.bitrateKbps().getAsDouble(), 1e-9);
    assertEquals(4.94, last.speed().getAsDouble(), 1e-9);
    assertEquals(1, last.duplicatedFrames());
    assertEquals(2, last.droppedFrames());
    assertTrue(last.finished());
  }

  @Test
  void progressDerivesPercentageAndEta() {
    Progress p =
        new Progress(0, 0, Duration.ofSeconds(30), 0, java.util.OptionalDouble.empty(),
            java.util.OptionalDouble.of(2.0), 0, 0, false);
    assertEquals(25.0, p.percentOf(Duration.ofSeconds(120)).getAsDouble(), 1e-9);
    assertEquals(Optional.of(Duration.ofSeconds(45)), p.estimatedRemaining(Duration.ofSeconds(120)));
    assertTrue(p.percentOf(Duration.ZERO).isEmpty());
  }

  @Test
  void parsesLogLinesWithAndWithoutContext() {
    LogLine plain = LogLineParser.parse("[info]   Stream #0:0 -> #0:0 (h264 -> h264)");
    assertEquals(LogLevel.INFO, plain.level());
    assertEquals(Optional.empty(), plain.context());
    assertEquals("  Stream #0:0 -> #0:0 (h264 -> h264)", plain.message());

    LogLine withContext = LogLineParser.parse("[libx264 @ 0x55f12d29ad80] [warning] VBV underflow");
    assertEquals(LogLevel.WARNING, withContext.level());
    assertEquals(Optional.of("libx264 @ 0x55f12d29ad80"), withContext.context());
    assertEquals("VBV underflow", withContext.message());

    LogLine error = LogLineParser.parse("[error] /nope.mkv: No such file or directory");
    assertEquals(LogLevel.ERROR, error.level());

    LogLine unprefixed = LogLineParser.parse("something odd");
    assertEquals(LogLevel.INFO, unprefixed.level());
    assertEquals("something odd", unprefixed.message());
  }

  @Test
  void logTailKeepsOnlyTheMostRecentLines() {
    LogTail tail = new LogTail(3);
    for (int i = 0; i < 5; i++) {
      tail.add(new LogLine(LogLevel.INFO, Optional.empty(), "line " + i));
    }
    assertEquals(List.of("line 2", "line 3", "line 4"), tail.snapshot().stream().map(LogLine::message).toList());
  }

  @Test
  void displayStringIsShellSafe() {
    assertEquals(
        "ffmpeg -i '/media/My Movie.mkv' -metadata 'title=It'\\''s' out.mp4",
        CommandLines.toDisplayString(
            List.of("ffmpeg", "-i", "/media/My Movie.mkv", "-metadata", "title=It's", "out.mp4")));
  }
}
