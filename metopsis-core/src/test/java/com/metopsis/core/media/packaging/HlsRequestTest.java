package com.metopsis.core.media.packaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.metopsis.core.media.VideoCodec;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.Test;

class HlsRequestTest {

  private static final Path SOURCE = Path.of("in", "movie.mkv");
  private static final Path OUT = Path.of("out");

  @Test
  void theBuilderValidatesTheValuesTogether() {
    HlsRequest request = HlsRequest.of(SOURCE, OUT);

    // one wither at a time fails: merging is refused while the request still has video
    assertThrows(IllegalArgumentException.class, () -> request.withMaster(MasterMode.MERGE));
    HlsRequest merge = request.toBuilder().master(MasterMode.MERGE).contents(Set.of(HlsContent.AUDIO)).build();

    assertEquals(HlsRequest.addTracks(SOURCE, OUT, HlsContent.AUDIO), merge);
    assertThrows(
        IllegalArgumentException.class,
        () -> request.toBuilder().codec(VideoCodec.HEVC).segmentFormat(SegmentFormat.MPEG_TS).build());
  }

  @Test
  void withersKeepEveryOtherValue() {
    HlsRequest request = HlsRequest.of(SOURCE, OUT).withCodec(VideoCodec.HEVC).withSegmentDuration(Duration.ofSeconds(4));

    assertEquals(VideoCodec.HEVC, request.codec());
    assertEquals(Duration.ofSeconds(4), request.segmentDuration());
    assertEquals(SOURCE.toAbsolutePath().normalize(), request.source());
    assertEquals(HlsRequest.of(SOURCE, OUT), request.toBuilder().codec(VideoCodec.H264).segmentDuration(Duration.ofSeconds(6)).build());
  }

  @Test
  void trackOptionsBuildTheSameWayAndValidate() {
    TrackOptions options = TrackOptions.defaults().withLanguage("ita").withDefault(true);

    assertEquals(options, TrackOptions.defaults().toBuilder().language(java.util.Optional.of("ita")).makeDefault(true).build());
    assertThrows(IllegalArgumentException.class, () -> options.toBuilder().name(java.util.Optional.of("bad name")).build());
  }
}
