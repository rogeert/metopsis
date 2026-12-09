package com.metopsis.server.api.view;

import java.util.Objects;

/**
 * One stream of a source, with what can be made of it.
 *
 * @param index the absolute index, as an {@code extract} task's {@code stream} takes it
 * @param position 1-based among the streams of its kind, as an {@code hls-audio} or {@code
 *     hls-subtitles} task's {@code track} takes it
 * @param language ISO 639-2 as tagged; null when untagged or {@code und}
 * @param channels audio only
 * @param width video only
 * @param frameRate video only, frames per second
 * @param hdr video only: PQ or HLG transfer
 * @param textBased subtitles only: text (SubRip, ASS, WebVTT), which can become WebVTT; image
 *     subtitles (PGS, VobSub) cannot
 * @param bitRate bits per second, when the container says
 * @param extension the file type it is best extracted to as a copy ({@code ac3}, {@code srt},
 *     {@code sup})
 * @param folder the folder an HLS package names it ({@code it} for Italian); null for video and
 *     untagged tracks, which are numbered
 * @param packageable whether it can go into an HLS package: video, audio, and text subtitles
 */
public record StreamView(
    int index,
    StreamKind kind,
    int position,
    String codec,
    @Nullable String codecLongName,
    @Nullable String language,
    @Nullable String title,
    boolean isDefault,
    boolean forced,
    @Nullable Integer channels,
    @Nullable String channelLayout,
    @Nullable Integer sampleRate,
    @Nullable Integer width,
    @Nullable Integer height,
    @Nullable Double frameRate,
    boolean hdr,
    boolean textBased,
    @Nullable Long bitRate,
    String extension,
    @Nullable String folder,
    boolean packageable) {

  public StreamView {
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(codec, "codec");
    Objects.requireNonNull(extension, "extension");
  }
}
