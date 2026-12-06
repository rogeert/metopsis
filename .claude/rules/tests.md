---
paths:
  - "**/src/test/**"
---

# Test rules

- JUnit 5 (`junit-jupiter`). Assertions from `org.junit.jupiter.api.Assertions`; no AssertJ.
- Never commit media files. Generate them with lavfi sources (`testsrc2`, `sine`) in
  `@BeforeAll` or a lazy fixture (see `metopsis-it/.../TestMedia`).
- Tests that need FFmpeg must skip themselves (`assumeTrue`) when `FFmpegBinary.locate()` fails.
- Integration tests that run FFmpeg go in `metopsis-it` (`*IT.java`, run by failsafe).
- No ordering by sleeps; wait on futures/conditions with a deadline.
- Assert exact strings for rendered commands, filtergraphs and playlists: they are the contract
  with FFmpeg and players.
