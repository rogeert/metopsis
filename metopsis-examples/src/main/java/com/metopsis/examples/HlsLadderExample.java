package com.metopsis.examples;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.core.execution.Progress;
import com.metopsis.media.VideoCodec;
import com.metopsis.media.hardware.HardwareProfile;
import com.metopsis.media.ladder.VideoRendition;
import com.metopsis.media.packaging.HlsPackager;
import com.metopsis.media.packaging.HlsPlan;
import com.metopsis.media.packaging.HlsPlanner;
import com.metopsis.media.packaging.HlsRequest;
import com.metopsis.media.packaging.PackagingListener;
import com.metopsis.media.packaging.PackagingStep;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;

/**
 * Packages a title as HLS/CMAF with the standard ladder. Prints the plan first (a dry run), then
 * executes it.
 *
 * <p>Usage: {@code HlsLadderExample <input> <output dir> [cpu|nvenc|vaapi|qsv|videotoolbox] [h264|hevc|av1]}
 */
public final class HlsLadderExample {

  private HlsLadderExample() {}

  public static void main(String[] args) throws InterruptedException {
    if (args.length < 2) {
      System.err.println("Usage: HlsLadderExample <input> <output dir> [cpu|nvenc|vaapi|qsv|videotoolbox] [h264|hevc|av1]");
      System.exit(2);
    }
    FFmpegBinary binary = FFmpegBinary.locate();
    Path input = Path.of(args[0]);
    HardwareProfile hardware =
        switch (args.length > 2 ? args[2] : "cpu") {
          case "nvenc" -> HardwareProfile.nvenc();
          case "vaapi" -> HardwareProfile.vaapi();
          case "qsv" -> HardwareProfile.qsv();
          case "videotoolbox" -> HardwareProfile.videoToolbox();
          default -> HardwareProfile.cpu();
        };
    VideoCodec codec = args.length > 3 ? VideoCodec.valueOf(args[3].toUpperCase(Locale.ROOT)) : VideoCodec.H264;

    HlsPlan plan =
        HlsPlanner.plan(
            FFprobe.of(binary).probe(input),
            HlsRequest.of(input, Path.of(args[1])).withHardware(hardware).withCodec(codec));

    System.out.println("Plan (" + hardware.name() + ", " + codec + "):");
    for (VideoRendition v : plan.video()) {
      System.out.printf(
          "  %-8s %4dx%-4d %5d kbps (peak %5d)  %s%n",
          v.name(), v.width(), v.height(), v.bitrateKbps(), v.maxRateKbps(), v.level().codecs());
    }
    plan.audio().forEach(a -> System.out.println("  " + a.name() + "  " + a.displayName() + (a.isDefault() ? " (default)" : "")));
    plan.subtitles().forEach(s -> System.out.println("  " + s.name() + "  " + s.displayName()));
    plan.warnings().forEach(w -> System.out.println("  ! " + w));
    System.out.println("Steps: " + plan.steps().stream().map(PackagingStep::id).toList());

    Duration total = plan.duration().orElse(null);
    Path master =
        HlsPackager.of(FFmpeg.of(binary))
            .run(
                plan,
                new PackagingListener() {
                  @Override
                  public void progress(PackagingStep.Encode step, Progress p) {
                    System.out.printf("\r  %-16s %5.1f%%  %s   ", step.id(), p.percentOf(total).orElse(0),
                        p.speed().isPresent() ? "%.2fx".formatted(p.speed().getAsDouble()) : "");
                  }

                  @Override
                  public void stepFinished(PackagingStep step) {
                    System.out.printf("\r  %-16s done%30s%n", step.id(), "");
                  }
                });
    System.out.println("Master playlist: " + master);
  }
}
