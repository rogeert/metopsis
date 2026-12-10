package com.metopsis.core.media.packaging;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SegmentEncryptorTest {

  @TempDir Path tmp;

  private HlsEncryption encryption() {
    return new HlsEncryption(UUID.fromString("7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e"), tmp.resolve("keys"));
  }

  /** A rendition as FFmpeg leaves it in the clear folder. */
  private Path clearRendition(String playlist, String... files) throws IOException {
    Path dir = tmp.resolve("pkg/video/720p");
    Path clear = Files.createDirectories(dir.resolve(".clear"));
    Files.writeString(clear.resolve("playlist.m3u8"), playlist);
    for (String f : files) {
      Files.writeString(clear.resolve(f), "clear bytes of " + f + " ".repeat(f.length() * 3));
    }
    return dir;
  }

  private static final String FMP4 =
      """
      #EXTM3U
      #EXT-X-VERSION:7
      #EXT-X-TARGETDURATION:4
      #EXT-X-MEDIA-SEQUENCE:0
      #EXT-X-PLAYLIST-TYPE:VOD
      #EXT-X-INDEPENDENT-SEGMENTS
      #EXT-X-MAP:URI="init.mp4"
      #EXTINF:4.000000,
      segment_00000.m4s
      #EXTINF:2.000000,
      segment_00001.m4s
      #EXT-X-ENDLIST
      """;

  @Test
  void segmentsAreEncryptedWithTheirSequenceNumberAndTheInitStaysClear() throws Exception {
    HlsEncryption enc = encryption();
    assertTrue(ContentKeys.ensure(enc));
    Path dir = clearRendition(FMP4, "init.mp4", "segment_00000.m4s", "segment_00001.m4s");
    byte[] clear1 = Files.readAllBytes(dir.resolve(".clear/segment_00001.m4s"));
    byte[] init = Files.readAllBytes(dir.resolve(".clear/init.mp4"));

    SegmentEncryptor.encrypt(enc, List.of(dir));

    assertFalse(Files.exists(dir.resolve(".clear")));
    assertEquals(
        FMP4.replace(
            "#EXT-X-MAP:URI=\"init.mp4\"\n",
            "#EXT-X-MAP:URI=\"init.mp4\"\n#EXT-X-KEY:METHOD=AES-128,URI=\"metopsis-key:7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e\"\n"),
        Files.readString(dir.resolve("playlist.m3u8")));
    assertArrayEquals(init, Files.readAllBytes(dir.resolve("init.mp4")));
    assertArrayEquals(clear1, decrypt(enc, 1, Files.readAllBytes(dir.resolve("segment_00001.m4s"))));
  }

  @Test
  void mpegTsGetsTheKeyBeforeTheFirstSegmentAndHonoursTheMediaSequence() throws Exception {
    HlsEncryption enc = encryption();
    ContentKeys.ensure(enc);
    String ts =
        "#EXTM3U\n#EXT-X-VERSION:6\n#EXT-X-TARGETDURATION:4\n#EXT-X-MEDIA-SEQUENCE:7\n#EXTINF:4.000000,\nsegment_00000.ts\n#EXT-X-ENDLIST\n";
    Path dir = clearRendition(ts, "segment_00000.ts");
    byte[] clear = Files.readAllBytes(dir.resolve(".clear/segment_00000.ts"));

    SegmentEncryptor.encrypt(enc, List.of(dir));

    assertTrue(
        Files.readString(dir.resolve("playlist.m3u8"))
            .contains("#EXT-X-MEDIA-SEQUENCE:7\n#EXT-X-KEY:METHOD=AES-128,URI=\"metopsis-key:7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e\"\n#EXTINF"));
    assertArrayEquals(clear, decrypt(enc, 7, Files.readAllBytes(dir.resolve("segment_00000.ts"))));
  }

  @Test
  void aRetryRedoesTheSameBytesAndAFinishedRenditionIsLeftAlone() throws Exception {
    HlsEncryption enc = encryption();
    ContentKeys.ensure(enc);
    Path dir = clearRendition(FMP4, "init.mp4", "segment_00000.m4s", "segment_00001.m4s");
    // a crash after the first segment: the clear folder is still there
    Path copy = Files.createDirectories(tmp.resolve("copy"));
    for (String f : List.of("playlist.m3u8", "init.mp4", "segment_00000.m4s", "segment_00001.m4s")) {
      Files.copy(dir.resolve(".clear").resolve(f), copy.resolve(f));
    }
    SegmentEncryptor.encrypt(enc, List.of(dir));
    byte[] first = Files.readAllBytes(dir.resolve("segment_00000.m4s"));
    Files.move(copy, dir.resolve(".clear"));
    SegmentEncryptor.encrypt(enc, List.of(dir));
    assertArrayEquals(first, Files.readAllBytes(dir.resolve("segment_00000.m4s")));

    String playlist = Files.readString(dir.resolve("playlist.m3u8"));
    SegmentEncryptor.encrypt(enc, List.of(dir));
    assertEquals(playlist, Files.readString(dir.resolve("playlist.m3u8")));
  }

  @Test
  void aCrashWhileDeletingTheClearFilesIsFinishedByTheRetry() throws Exception {
    HlsEncryption enc = encryption();
    ContentKeys.ensure(enc);
    Path dir = clearRendition(FMP4, "init.mp4", "segment_00000.m4s", "segment_00001.m4s");
    SegmentEncryptor.encrypt(enc, List.of(dir));
    String playlist = Files.readString(dir.resolve("playlist.m3u8"));
    // what a crash part-way through the delete leaves: the renamed folder, some files gone
    Path trash = Files.createDirectories(dir.resolve(".clear-deleting"));
    Files.writeString(trash.resolve("playlist.m3u8"), FMP4);
    Files.writeString(trash.resolve("init.mp4"), "init");

    SegmentEncryptor.encrypt(enc, List.of(dir));

    assertFalse(Files.exists(trash));
    assertEquals(playlist, Files.readString(dir.resolve("playlist.m3u8")));
  }

  @Test
  void segmentsAfterANonZeroMediaSequenceCountUpFromIt() throws Exception {
    HlsEncryption enc = encryption();
    ContentKeys.ensure(enc);
    Path dir = clearRendition(FMP4.replace("MEDIA-SEQUENCE:0", "MEDIA-SEQUENCE:41"), "init.mp4", "segment_00000.m4s", "segment_00001.m4s");
    byte[] clear0 = Files.readAllBytes(dir.resolve(".clear/segment_00000.m4s"));
    byte[] clear1 = Files.readAllBytes(dir.resolve(".clear/segment_00001.m4s"));

    SegmentEncryptor.encrypt(enc, List.of(dir));

    assertArrayEquals(clear0, decrypt(enc, 41, Files.readAllBytes(dir.resolve("segment_00000.m4s"))));
    assertArrayEquals(clear1, decrypt(enc, 42, Files.readAllBytes(dir.resolve("segment_00001.m4s"))));
  }

  @Test
  void byteRangeSegmentsAreRefused() throws Exception {
    HlsEncryption enc = encryption();
    ContentKeys.ensure(enc);
    Path ranged = clearRendition(FMP4.replace("#EXTINF:2.000000,\n", "#EXTINF:2.000000,\n#EXT-X-BYTERANGE:100@0\n"), "init.mp4", "segment_00000.m4s", "segment_00001.m4s");
    IOException e = assertThrows(IOException.class, () -> SegmentEncryptor.encrypt(enc, List.of(ranged)));
    assertTrue(e.getMessage().contains("byte-range"), e.getMessage());
    assertTrue(Files.isDirectory(ranged.resolve(".clear")), "nothing is deleted");

    Files.writeString(ranged.resolve(".clear/playlist.m3u8"), FMP4.replace("URI=\"init.mp4\"", "URI=\"init.mp4\",BYTERANGE=\"720@0\""));
    assertThrows(IOException.class, () -> SegmentEncryptor.encrypt(enc, List.of(ranged)));
  }

  @Test
  void nothingToEncryptAndOddUrisAreErrors() throws Exception {
    HlsEncryption enc = encryption();
    ContentKeys.ensure(enc);
    Path empty = Files.createDirectories(tmp.resolve("pkg/audio/it"));
    assertThrows(IOException.class, () -> SegmentEncryptor.encrypt(enc, List.of(empty)));
    Path dir = clearRendition(FMP4.replace("segment_00001.m4s", "../segment_00001.m4s"), "init.mp4", "segment_00000.m4s");
    IOException e = assertThrows(IOException.class, () -> SegmentEncryptor.encrypt(enc, List.of(dir)));
    assertTrue(e.getMessage().contains("unexpected segment URI"), e.getMessage());
  }

  @Test
  void aKeyIsMadeOnceAndNeverReplaced() throws Exception {
    HlsEncryption enc = encryption();
    assertTrue(ContentKeys.ensure(enc));
    byte[] key = Files.readAllBytes(enc.keyFile());
    assertEquals(ContentKeys.KEY_BYTES, key.length);
    assertFalse(ContentKeys.ensure(enc));
    assertArrayEquals(key, Files.readAllBytes(enc.keyFile()));
    assertEquals(List.of(enc.keyFile()), Files.list(enc.keyStore()).toList(), "no temporary files left");

    HlsEncryption missing = new HlsEncryption(UUID.randomUUID(), enc.keyStore());
    IOException e = assertThrows(IOException.class, () -> ContentKeys.requireExisting(missing));
    assertTrue(e.getMessage().contains("is not in the key store"), e.getMessage());
    Files.write(missing.keyFile(), new byte[5]);
    assertThrows(IOException.class, () -> ContentKeys.ensure(missing));
  }

  @Test
  void keyUrisNameTheirKey() {
    HlsEncryption enc = encryption();
    assertEquals("metopsis-key:7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e", enc.keyUri());
    assertEquals(java.util.Optional.of(enc.kid()), HlsEncryption.kidOf(enc.keyUri()));
    assertTrue(HlsEncryption.kidOf("metopsis-key:nope").isEmpty());
    assertTrue(HlsEncryption.kidOf("https://example.com/key").isEmpty());
  }

  static byte[] decrypt(HlsEncryption enc, long sequence, byte[] data) throws Exception {
    Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
    c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(Files.readAllBytes(enc.keyFile()), "AES"), new IvParameterSpec(SegmentEncryptor.iv(sequence)));
    return c.doFinal(data);
  }

  @Test
  void theIvIsTheSequenceNumberBigEndian() {
    byte[] iv = SegmentEncryptor.iv(258);
    assertEquals(16, iv.length);
    assertEquals(1, iv[14]);
    assertEquals(2, iv[15]);
    assertEquals(0, iv[0]);
  }
}
