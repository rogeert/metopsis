package com.metopsis.server.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class PlaybackChecksTest {

  @Test
  void everyUriOfAPlaylistIsFound() {
    String master =
        """
        #EXTM3U
        #EXT-X-SESSION-KEY:METHOD=AES-128,URI="/movie/1/key/AAA"
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="English",URI="/movie/1/playlist/BBB"
        #EXT-X-STREAM-INF:BANDWIDTH=1
        /movie/1/playlist/CCC

        """;
    assertEquals(List.of("/movie/1/key/AAA", "/movie/1/playlist/BBB", "/movie/1/playlist/CCC"), PlaybackChecks.uris(master));
  }

  @Test
  void clearFmp4IsRecognisedByItsFirstBox() {
    assertTrue(PlaybackChecks.isPlainFmp4(box("moof")));
    assertTrue(PlaybackChecks.isPlainFmp4(box("styp")));
    assertFalse(PlaybackChecks.isPlainFmp4(new byte[] {(byte) 0x9a, 0x11, 0x00, 0x7f, 0x2e, 0x01, 0x02, 0x03, 0x04}));
    assertFalse(PlaybackChecks.isPlainFmp4(new byte[3]));
  }

  @Test
  void flippingChangesOneTokenCharacter() {
    String url = "http://h/movie/1/master/0123456789ABCDEFGHJK";
    String flipped = PlaybackChecks.flip(url);
    assertNotEquals(url, flipped);
    assertEquals(url.length(), flipped.length());
    assertTrue(flipped.startsWith("http://h/movie/1/master/"));
  }

  private static byte[] box(String type) {
    byte[] bytes = new byte[16];
    bytes[3] = 16;
    System.arraycopy(type.getBytes(StandardCharsets.ISO_8859_1), 0, bytes, 4, 4);
    return bytes;
  }
}
