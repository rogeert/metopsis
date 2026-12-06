package com.metopsis.core.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class FilePathsTest {

  @Test
  void rendersAbsoluteNormalizedPathsWithForwardSlashes() {
    String rendered = FilePaths.argument(Path.of("out", "..", "out", "movie", "%v", "index.m3u8"));

    assertFalse(rendered.contains("\\"), rendered);
    assertFalse(rendered.contains(".."), rendered);
    assertTrue(Path.of(rendered).isAbsolute(), rendered);
    assertTrue(rendered.endsWith("/out/movie/%v/index.m3u8"), rendered);
    assertEquals(Path.of("out/movie/%v/index.m3u8").toAbsolutePath(), Path.of(rendered));
  }

  @Test
  void inputsAndOutputsUseTheSameRendering() {
    Path file = Path.of("media", "in.mkv");
    assertEquals(FilePaths.argument(file), Input.of(file).url());
    assertEquals(FilePaths.argument(file), Output.to(file).url());
  }
}
