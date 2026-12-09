package com.metopsis.core.media.packaging;

import com.metopsis.core.hls.MasterPlaylist;
import com.metopsis.core.hls.MasterUpdate;
import com.metopsis.core.hls.Rendition;
import com.metopsis.core.hls.SessionKey;
import com.metopsis.core.hls.VariantStream;
import com.metopsis.core.media.ladder.VideoRendition;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;

/**
 * The master playlist of a plan, or what a merge adds to an existing one. FFmpeg writes only the
 * media playlists: names, languages, groups and {@code CODECS} come from here, the same whichever
 * strategy produced the media.
 */
final class MasterComposer {

  private static final String AAC_CODECS = "mp4a.40.2";
  /** Subtitles play from {@code EXT-X-VERSION} 3. */
  private static final int SUBTITLES_VERSION = 3;

  private final HlsRequest request;

  MasterComposer(HlsRequest request) {
    this.request = request;
  }

  MasterPlaylist playlist(List<VideoRendition> video, List<AudioRendition> audio, List<SubtitleRendition> subtitles) {
    List<Rendition> renditions = new ArrayList<>();
    audio.forEach(a -> renditions.add(rendition(a)));
    subtitles.forEach(s -> renditions.add(rendition(s)));
    Optional<String> audioGroup = audio.isEmpty() ? Optional.empty() : Optional.of(PackageLayout.AUDIO_GROUP);
    Optional<String> subtitleGroup = subtitles.isEmpty() ? Optional.empty() : Optional.of(PackageLayout.SUBTITLE_GROUP);
    long audioBps = audio.isEmpty() ? 0 : audioBps();
    List<VariantStream> variants = new ArrayList<>();
    for (VideoRendition v : video) {
      variants.add(videoVariant(v, audioBps, audioGroup, subtitleGroup));
    }
    if (video.isEmpty()) {
      // an audio-only package: one variant, the default track, switching language through the group
      AudioRendition main = audio.stream().filter(AudioRendition::isDefault).findFirst().orElse(audio.getFirst());
      variants.add(
          new VariantStream(
              PackageLayout.uri(PackageLayout.path(main)), audioBps, OptionalLong.of(audioBps), List.of(AAC_CODECS),
              Optional.empty(), OptionalDouble.empty(), audioGroup, subtitleGroup));
    }
    List<SessionKey> keys = request.encryption().map(e -> List.of(SessionKey.aes128(e.keyUri()))).orElse(List.of());
    return new MasterPlaylist(version(), true, renditions, variants, keys);
  }

  /** What a {@link MasterMode#MERGE} plan adds to the package's master. */
  List<MasterUpdate> updates(List<AudioRendition> audio, List<SubtitleRendition> subtitles) {
    List<MasterUpdate> updates = new ArrayList<>();
    audio.forEach(a -> updates.add(new MasterUpdate(rendition(a), List.of(AAC_CODECS), audioBps(), version())));
    subtitles.forEach(s -> updates.add(new MasterUpdate(rendition(s), List.of(), 0, SUBTITLES_VERSION)));
    return updates;
  }

  private VariantStream videoVariant(VideoRendition v, long audioBps, Optional<String> audioGroup, Optional<String> subtitleGroup) {
    // without VBV the peak is unbounded; 120 % of the target is an estimate
    boolean vbv = request.hardware().supportsVbv(request.codec());
    long peakVideoBps = (vbv ? v.maxRateKbps() : Math.round(v.bitrateKbps() * 1.2)) * 1000L;
    List<String> codecs = new ArrayList<>(List.of(v.level().codecs()));
    audioGroup.ifPresent(g -> codecs.add(AAC_CODECS));
    return new VariantStream(
        PackageLayout.uri(PackageLayout.path(v)),
        peakVideoBps + audioBps,
        OptionalLong.of(v.bitrateKbps() * 1000L + audioBps),
        codecs,
        Optional.of(new VariantStream.Resolution(v.width(), v.height())),
        OptionalDouble.of(v.frameRate()),
        audioGroup,
        subtitleGroup);
  }

  private Rendition rendition(AudioRendition a) {
    return Rendition.audio(
        PackageLayout.AUDIO_GROUP, a.displayName(), a.language(), a.isDefault(), request.audio().channels(),
        PackageLayout.uri(PackageLayout.path(a)));
  }

  private static Rendition rendition(SubtitleRendition s) {
    return Rendition.subtitles(
        PackageLayout.SUBTITLE_GROUP, s.displayName(), s.language(), s.isDefault(), s.forced(),
        PackageLayout.uri(PackageLayout.path(s)));
  }

  private long audioBps() {
    return request.audio().bitrateKbps() * 1000L;
  }

  /** fMP4 segments need {@code EXT-X-VERSION} 7. */
  private int version() {
    return request.segmentFormat() == SegmentFormat.FMP4 ? 7 : 6;
  }
}
