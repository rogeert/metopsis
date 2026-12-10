package com.metopsis.core.media.hardware;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.command.Output;
import com.metopsis.core.filter.Filter;
import com.metopsis.core.media.EncoderSpeed;
import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.Requirements;
import com.metopsis.core.media.VideoCodec;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Each profile's encoder options and requirements, exactly: they are what FFmpeg receives. */
class HardwareProfileTest {

  private static final SourceTraits PLAIN = new SourceTraits(false, false);
  private static final SourceTraits INTERLACED = new SourceTraits(true, false);
  private static final SourceTraits INTERLACED_HDR = new SourceTraits(true, true);

  private static List<String> encoder(HardwareProfile profile, VideoCodec codec) {
    return profile.configureEncoder(Output.to("out.m3u8"), codec).toArguments();
  }

  @Test
  void cpuConfiguresEachSoftwareEncoder() {
    assertEquals(
        List.of("-c:v", "libx264", "-preset", "medium", "-profile:v", "high", "-forced-idr", "1", "out.m3u8"),
        encoder(HardwareProfile.cpu(), VideoCodec.H264));
    assertEquals(
        List.of("-c:v", "libx265", "-preset", "slow", "-profile:v", "main", "-forced-idr", "1",
            "-x265-params", "open-gop=0:log-level=warning", "-tag:v", "hvc1", "out.m3u8"),
        encoder(HardwareProfile.cpu().withSpeed(EncoderSpeed.QUALITY), VideoCodec.HEVC));
    assertEquals(
        List.of("-c:v", "libsvtav1", "-preset", "10", "out.m3u8"),
        encoder(HardwareProfile.cpu().withSpeed(EncoderSpeed.FAST), VideoCodec.AV1));
  }

  @Test
  void gpuProfilesPutTheirOptionsBeforeTheCodecProfile() {
    assertEquals(
        List.of("-c:v", "hevc_nvenc", "-gpu", "1", "-preset", "p5", "-tune", "hq", "-rc", "vbr", "-spatial-aq", "1",
            "-forced-idr", "1", "-profile:v", "main", "-tag:v", "hvc1", "out.m3u8"),
        encoder(HardwareProfile.nvenc().withDevice(1), VideoCodec.HEVC));
    assertEquals(
        List.of("-c:v", "h264_qsv", "-preset", "medium", "-forced_idr", "1", "-profile:v", "high", "out.m3u8"),
        encoder(HardwareProfile.qsv(), VideoCodec.H264));
    assertEquals(List.of("-c:v", "av1_vaapi", "-rc_mode", "VBR", "out.m3u8"), encoder(HardwareProfile.vaapi(), VideoCodec.AV1));
    assertEquals(
        List.of("-c:v", "h264_videotoolbox", "-allow_sw", "0", "-profile:v", "high", "out.m3u8"),
        encoder(HardwareProfile.videoToolbox(), VideoCodec.H264));
    assertThrows(MediaPlanningException.class, () -> encoder(HardwareProfile.videoToolbox(), VideoCodec.AV1));
  }

  @Test
  void zeroCopyScalesOnTheGpu() {
    assertEquals(
        List.of(Filter.of("scale_cuda").arg("w", 1280).arg("h", 720).arg("format", "nv12")),
        HardwareProfile.nvenc().scale(1280, 720));
    assertEquals(
        List.of(Filter.of("scale").arg("w", 1280).arg("h", 720), Filter.of("format").arg("yuv420p")),
        HardwareProfile.nvenc().withZeroCopy(false).scale(1280, 720));
    assertEquals("scale_vaapi", HardwareProfile.vaapi().scale(640, 360).getFirst().name());
    assertEquals("scale_qsv", HardwareProfile.qsv().scale(640, 360).getFirst().name());
  }

  @Test
  void onlyTheCpuToneMaps() {
    List<String> cpu = HardwareProfile.cpu().preprocess(INTERLACED_HDR).stream().map(Filter::name).toList();
    assertEquals(List.of("bwdif", "zscale", "format", "zscale", "tonemap", "zscale", "format"), cpu);

    for (HardwareProfile gpu : List.of(HardwareProfile.nvenc(), HardwareProfile.vaapi(), HardwareProfile.qsv(), HardwareProfile.videoToolbox())) {
      MediaPlanningException e = assertThrows(MediaPlanningException.class, () -> gpu.preprocess(INTERLACED_HDR));
      assertTrue(e.getMessage().contains("not " + gpu.name()), e.getMessage());
    }
    assertEquals(List.of(Filter.of("bwdif_cuda").arg("mode", "send_frame")), HardwareProfile.nvenc().preprocess(INTERLACED));
    assertEquals(List.of(), HardwareProfile.vaapi().preprocess(PLAIN));
  }

  @Test
  void requirementsFollowTheFiltersUsed() {
    assertEquals(
        new Requirements(Set.of("h264_nvenc"), Set.of("split", "setsar", "scale_cuda", "bwdif_cuda"), Set.of("cuda")),
        HardwareProfile.nvenc().requirements(VideoCodec.H264, INTERLACED));
    assertEquals(
        new Requirements(Set.of("hevc_nvenc"), Set.of("split", "setsar", "scale", "format"), Set.of("cuda")),
        HardwareProfile.nvenc().withZeroCopy(false).requirements(VideoCodec.HEVC, PLAIN));
    assertEquals(
        new Requirements(Set.of("libx264"), Set.of("split", "setsar", "scale", "format", "bwdif", "zscale", "tonemap"), Set.of()),
        HardwareProfile.cpu().requirements(VideoCodec.H264, INTERLACED_HDR));
    assertEquals(
        new Requirements(Set.of("av1_qsv"), Set.of("split", "setsar", "scale_qsv", "deinterlace_qsv"), Set.of("qsv")),
        HardwareProfile.qsv().requirements(VideoCodec.AV1, INTERLACED));
  }
}
