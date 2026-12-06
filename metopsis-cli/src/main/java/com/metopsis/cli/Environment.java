package com.metopsis.cli;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;

/** FFmpeg, located once per command. */
record Environment(FFmpegBinary binary, FFmpeg ffmpeg, FFprobe ffprobe) {

  static Environment locate() {
    FFmpegBinary binary = FFmpegBinary.locate();
    return new Environment(binary, FFmpeg.of(binary), FFprobe.of(binary));
  }
}
