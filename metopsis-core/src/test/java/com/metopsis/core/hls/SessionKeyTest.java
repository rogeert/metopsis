package com.metopsis.core.hls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SessionKeyTest {

  private static final String ENCRYPTED =
      """
      #EXTM3U
      #EXT-X-VERSION:7
      #EXT-X-INDEPENDENT-SEGMENTS
      #EXT-X-SESSION-KEY:METHOD=AES-128,URI="metopsis-key:7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e"

      #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Italian",LANGUAGE="it",DEFAULT=YES,AUTOSELECT=YES,CHANNELS="2",URI="audio/it/playlist.m3u8"

      #EXT-X-STREAM-INF:BANDWIDTH=1000000,CODECS="avc1.64001f,mp4a.40.2",AUDIO="audio"
      video/720p/playlist.m3u8
      """;

  @Test
  void aSessionKeyIsReadAndWrittenBackUnchanged() {
    MasterPlaylist master = PlaylistParser.parseMaster(ENCRYPTED);
    assertEquals(List.of(SessionKey.aes128("metopsis-key:7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e")), master.sessionKeys());
    assertEquals(ENCRYPTED, PlaylistWriter.write(master));
  }

  @Test
  void ivAndKeyFormatAreKept() {
    String text = ENCRYPTED.replace("URI=\"metopsis-key:", "IV=0x0000000000000000000000000000002A,URI=\"metopsis-key:");
    SessionKey key = PlaylistParser.parseMaster(text).sessionKeys().getFirst();
    assertEquals(Optional.of("0x0000000000000000000000000000002A"), key.iv());
    String written = PlaylistWriter.write(PlaylistParser.parseMaster(text));
    assertTrue(written.contains("#EXT-X-SESSION-KEY:METHOD=AES-128,URI=\"metopsis-key:7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e\",IV=0x0000000000000000000000000000002A\n"), written);
  }

  @Test
  void aMergeKeepsTheSessionKey() {
    MasterPlaylist master = PlaylistParser.parseMaster(ENCRYPTED);
    MasterPlaylist merged =
        new MasterUpdate(
                Rendition.audio("audio", "English", Optional.of("en"), false, 2, "audio/en/playlist.m3u8"), List.of("mp4a.40.2"), 128_000, 7)
            .applyTo(master);
    assertEquals(master.sessionKeys(), merged.sessionKeys());
  }

  @Test
  void whatTheModelCannotCarryIsRefused() {
    PlaylistParseException none =
        assertThrows(PlaylistParseException.class, () -> PlaylistParser.parseMaster(ENCRYPTED.replace("METHOD=AES-128", "METHOD=NONE")));
    assertTrue(none.getMessage().contains("AES-128 or SAMPLE-AES"), none.getMessage());
    assertThrows(
        PlaylistParseException.class,
        () -> PlaylistParser.parseMaster(ENCRYPTED.replace("METHOD=AES-128,", "METHOD=AES-128,KEYFORMATVERSIONS=\"1\",")));
  }
}
