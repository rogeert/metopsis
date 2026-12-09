package com.metopsis.core.filter;

/**
 * Factories for frequently used filters. Anything not here is one {@link Filter#of(String)} away;
 * codec- and ladder-specific filters belong in {@code com.metopsis.core.media}.
 */
public final class Filters {

  private Filters() {}

  /** {@code scale=w=W:h=H}; use {@code -2} to keep aspect ratio with an even dimension. */
  public static Filter scale(int width, int height) {
    return Filter.of("scale").arg("w", width).arg("h", height);
  }

  /** {@code scale} with expressions, e.g. {@code scale("min(1920,iw)", "-2")}. */
  public static Filter scale(String width, String height) {
    return Filter.of("scale").arg("w", width).arg("h", height);
  }

  /** {@code scale_cuda} keeps frames on the GPU (requires {@code -hwaccel_output_format cuda}). */
  public static Filter scaleCuda(int width, int height) {
    return Filter.of("scale_cuda").arg("w", width).arg("h", height);
  }

  /** {@code scale_vaapi} keeps frames on the GPU (requires {@code -hwaccel_output_format vaapi}). */
  public static Filter scaleVaapi(int width, int height) {
    return Filter.of("scale_vaapi").arg("w", width).arg("h", height);
  }

  /** {@code scale_qsv} keeps frames on the GPU (requires {@code -hwaccel_output_format qsv}). */
  public static Filter scaleQsv(int width, int height) {
    return Filter.of("scale_qsv").arg("w", width).arg("h", height);
  }

  /** {@code split=n}: duplicate a video stream into {@code n} pads. */
  public static Filter split(int outputs) {
    return Filter.of("split").arg(Integer.toString(outputs));
  }

  /** {@code asplit=n}: duplicate an audio stream into {@code n} pads. */
  public static Filter audioSplit(int outputs) {
    return Filter.of("asplit").arg(Integer.toString(outputs));
  }

  public static Filter fps(String rate) {
    return Filter.of("fps").arg(rate);
  }

  public static Filter format(String pixelFormat) {
    return Filter.of("format").arg(pixelFormat);
  }

  public static Filter setSampleAspectRatio(String ratio) {
    return Filter.of("setsar").arg(ratio);
  }

  public static Filter hardwareUpload() {
    return Filter.of("hwupload");
  }

  public static Filter hardwareDownload() {
    return Filter.of("hwdownload");
  }

  /** {@code null}: pass-through. */
  public static Filter passThrough() {
    return Filter.of("null");
  }
}
