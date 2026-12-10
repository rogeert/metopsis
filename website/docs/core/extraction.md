---
sidebar_position: 5
title: Stream extraction
---

# Stream extraction

`StreamExtraction` writes one stream of a file to a file of its own. The output extension decides the
format:

| Extension | Format |
|---|---|
| `.mka`, `.ac3`, `.m4a` | audio |
| `.srt`, `.vtt`, `.ass` | text subtitles |
| `.sup` | PGS (image) subtitles |
| `.mkv`, `.mp4` | video |

```java title="Extract.java"
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.core.media.extract.StreamExtraction;
import java.nio.file.Path;

public class Extract {
  public static void main(String[] args) throws InterruptedException {
    FFmpegBinary binary = FFmpegBinary.locate();
    Path movie = Path.of("/media/in/heat.mkv");

    // stream #3 (a SubRip track) to an .srt next to it, copied as it is
    StreamExtraction.Plan plan = StreamExtraction.plan(FFprobe.of(binary).probe(movie),
        StreamExtraction.Request.copy(movie, 3, Path.of("/media/out/heat.en.srt")));
    System.out.println(plan.description());
    FFmpeg.of(binary).run(plan.command()).orThrow();
  }
}
```

- `Request.copy(input, streamIndex, output)` copies the stream as it is. A request with a codec (such as
  `aac`) re-encodes it.
- Planning refuses requests that cannot work, and the message says how to fix them:
  - **Image subtitles to `.srt`** would need OCR. Extract them to `.sup` or `.mks` instead.
  - **DTS cannot be copied into `.m4a`.** Use `.dts` or `.mka`, or re-encode to AAC.
- `Plan.requirements()` can be checked against `binary.capabilities()`, as for packaging.
