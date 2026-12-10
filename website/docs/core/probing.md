---
sidebar_position: 3
title: Probing
---

# Probing

`FFprobe` runs `ffprobe` with JSON output and parses the result into a `ProbeResult`. Streams are a sealed
type, so a `switch` over them is exhaustive:

```java title="Probing.java"
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.core.probe.AudioStream;
import com.metopsis.core.probe.OtherStream;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.probe.StreamInfo;
import com.metopsis.core.probe.SubtitleStream;
import com.metopsis.core.probe.VideoStream;
import java.nio.file.Path;
import java.time.Duration;

public class Probing {
  public static void main(String[] args) throws InterruptedException {
    FFprobe ffprobe = FFprobe.of(FFmpegBinary.locate()).withTimeout(Duration.ofSeconds(30));
    ProbeResult probe = ffprobe.probe(Path.of(args[0]));

    System.out.println("length: " + probe.duration().map(Duration::toString).orElse("unknown"));
    probe.primaryVideo().ifPresent(v -> System.out.println("picture: " + v.width() + "x" + v.height()));

    for (StreamInfo stream : probe.streams()) {
      String codec = stream.header().codecName().orElse("?");
      String language = stream.header().language().orElse("und");
      String line = switch (stream) {           // sealed: no default needed
        case VideoStream v -> "#%d video %s %dx%d".formatted(v.header().index(), codec, v.width(), v.height());
        case AudioStream a -> "#%d audio %s %s, %d channels".formatted(a.header().index(), codec, language, a.channels().orElse(0));
        case SubtitleStream s -> "#%d subtitles %s %s%s".formatted(s.header().index(), codec, language, s.header().isForced() ? " (forced)" : "");
        case OtherStream o -> "#%d other %s".formatted(o.header().index(), codec);
      };
      System.out.println(line);
    }
  }
}
```

- `probe(Path)` reads a file. `probe(String)` takes any input FFmpeg understands, such as a URL.
- `withTimeout(Duration)` bounds the call. Without it, a network source can hang for a long time.
- Values a file may not state are optional in the model too: `duration()`, `codecName()`, `language()`,
  `channels()`. The model never invents a default.
- `header().index()` is the stream's absolute index in the file, as used in `-map 0:<index>`.
