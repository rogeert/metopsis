package com.metopsis.core.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class FilterGraphTest {

  @Test
  void escapesTheOfficialDrawtextExampleExactlyLikeTheFfmpegDocumentation() {
    // ffmpeg-filters(1), "Notes on filtergraph escaping"
    Filter drawtext =
        Filter.of("drawtext").arg("text", "this is a 'string': may contain one, or more, special characters");

    assertEquals(
        "drawtext=text=this is a \\'string\\'\\: may contain one, or more, special characters",
        drawtext.render());
    assertEquals(
        "drawtext=text=this is a \\\\\\'string\\\\\\'\\\\: may contain one\\, or more\\, special characters",
        FilterChain.of(drawtext).render());
  }

  @Test
  void expressionsWithCommasNeedNoManualQuoting() {
    assertEquals(
        "scale=w=min(1920\\,iw):h=-2",
        FilterChain.of(Filters.scale("min(1920,iw)", "-2")).render());
  }

  @Test
  void rendersChainsAndGraphs() {
    FilterGraph graph =
        FilterGraph.of(FilterChain.from("0:v").then(Filters.split(2)).to("a", "b"))
            .and(FilterChain.from("a").then(Filters.scaleCuda(1920, 1080)).to("hd"))
            .and(FilterChain.from("b").then(Filters.scaleCuda(1280, 720)).then(Filters.passThrough()).to("sd"));
    assertEquals(
        "[0:v]split=2[a][b];[a]scale_cuda=w=1920:h=1080[hd];[b]scale_cuda=w=1280:h=720,null[sd]",
        graph.render());
  }

  @Test
  void instanceNamesAndRawArguments() {
    assertEquals(
        "scale@main=w=iw/2:flags=bicubic",
        Filter.of("scale").named("main").rawArg("w", "iw/2").arg("flags", "bicubic").render());
  }

  @Test
  void validatesNamesAndLabels() {
    assertThrows(IllegalArgumentException.class, () -> Filter.of("scale;rm"));
    assertThrows(IllegalArgumentException.class, () -> FilterChain.from("a]b"));
    assertThrows(IllegalStateException.class, () -> FilterChain.from("0:v").render());
    assertThrows(IllegalStateException.class, () -> new FilterGraph(java.util.List.of()).render());
  }
}
