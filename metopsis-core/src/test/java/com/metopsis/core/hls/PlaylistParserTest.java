package com.metopsis.core.hls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;

class PlaylistParserTest {

  static MasterPlaylist movie() {
    return new MasterPlaylist(
        7,
        true,
        List.of(
            Rendition.audio("audio", "Italiano", Optional.of("it"), true, 2, "audio/it/playlist.m3u8"),
            Rendition.subtitles("subs", "Italiano", Optional.of("it"), false, false, "sub/it/playlist.m3u8")),
        List.of(
            new VariantStream(
                "video/1080p/playlist.m3u8",
                5_628_000,
                OptionalLong.of(5_128_000),
                List.of("avc1.640028", "mp4a.40.2"),
                Optional.of(new VariantStream.Resolution(1920, 1080)),
                OptionalDouble.of(23.976),
                Optional.of("audio"),
                Optional.of("subs")),
            new VariantStream(
                "video/720p/playlist.m3u8",
                3_000_000,
                OptionalLong.empty(),
                List.of("avc1.64001f", "mp4a.40.2"),
                Optional.of(new VariantStream.Resolution(1280, 720)),
                OptionalDouble.empty(),
                Optional.of("audio"),
                Optional.of("subs"))));
  }

  @Test
  void readsBackWhatTheWriterWrites() {
    MasterPlaylist master = movie();
    MasterPlaylist read = PlaylistParser.parseMaster(PlaylistWriter.write(master));
    assertEquals(PlaylistWriter.write(master), PlaylistWriter.write(read));
    assertEquals(master.renditions(), read.renditions());
    assertEquals(7, read.version());
    assertTrue(read.independentSegments());
  }

  @Test
  void quotedValuesKeepTheirCommasAndCommentsAndCrlfAreAccepted() {
    String text =
        "#EXTM3U\r\n# made elsewhere\r\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aud\",NAME=\"Dub, director\",DEFAULT=YES,URI=\"a.m3u8\"\r\n"
            + "#EXT-X-STREAM-INF:BANDWIDTH=900000,CODECS=\"avc1.64001e, mp4a.40.2\",AUDIO=\"aud\"\r\nv.m3u8\r\n";
    MasterPlaylist m = PlaylistParser.parseMaster(text);
    assertEquals("Dub, director", m.renditions().getFirst().name());
    assertTrue(m.renditions().getFirst().autoselect(), "DEFAULT=YES implies AUTOSELECT");
    assertEquals(List.of("avc1.64001e", "mp4a.40.2"), m.variants().getFirst().codecs());
    assertEquals(1, m.version());
  }

  @Test
  void refusesWhatItCouldNotWriteBackWithTheLine() {
    PlaylistParseException iframe =
        assertThrows(
            PlaylistParseException.class,
            () -> PlaylistParser.parseMaster("#EXTM3U\n#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=1,URI=\"i.m3u8\"\n"));
    assertEquals(2, iframe.line());
    assertTrue(iframe.getMessage().contains("EXT-X-I-FRAME-STREAM-INF"));
    assertThrows(
        PlaylistParseException.class,
        () -> PlaylistParser.parseMaster("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,CLOSED-CAPTIONS=NONE\nv.m3u8\n"));
    assertThrows(
        PlaylistParseException.class,
        () -> PlaylistParser.parseMaster("#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"x\",CHANNELS=\"16/JOC\",URI=\"a\"\n"));
    assertThrows(PlaylistParseException.class, () -> PlaylistParser.parseMaster("#EXTM3U\n#EXTINF:6,\ns.m4s\n"));
    assertThrows(PlaylistParseException.class, () -> PlaylistParser.parseMaster("video.m3u8\n"));
    assertThrows(PlaylistParseException.class, () -> PlaylistParser.parseMaster("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n"));
  }

  @Test
  void anAddedLanguageJoinsTheGroupAndBecomesDefaultOnlyWhenAsked() {
    Rendition english = Rendition.audio("audio", "English", Optional.of("en"), false, 2, "audio/en/playlist.m3u8");
    MasterPlaylist m = new MasterUpdate(english, List.of("mp4a.40.2"), 128_000, 7).applyTo(movie());
    assertEquals(
        List.of("audio/it/playlist.m3u8", "audio/en/playlist.m3u8", "sub/it/playlist.m3u8"),
        m.renditions().stream().map(Rendition::uri).toList());
    assertTrue(m.renditions().get(0).isDefault());
    assertFalse(m.renditions().get(1).isDefault());
    assertEquals(5_628_000, m.variants().getFirst().bandwidth(), "the group was there: bandwidth stays");

    Rendition defaultEnglish = Rendition.audio("x", "English", Optional.of("en"), true, 2, "audio/en/playlist.m3u8");
    MasterPlaylist again = new MasterUpdate(defaultEnglish, List.of("mp4a.40.2"), 128_000, 7).applyTo(m);
    assertEquals(3, again.renditions().size(), "same URI: replaced, not added");
    assertFalse(again.renditions().get(0).isDefault());
    assertTrue(again.renditions().get(1).isDefault());
    assertEquals("audio", again.renditions().get(1).groupId(), "joins the existing group");
  }

  @Test
  void aFirstSubtitleTrackIsReferencedByEveryVariant() {
    MasterPlaylist noSubs =
        new MasterPlaylist(
            6,
            true,
            List.of(),
            List.of(
                new VariantStream(
                    "v.m3u8", 1_000_000, OptionalLong.of(800_000), List.of("avc1.64001e"), Optional.empty(), OptionalDouble.empty(),
                    Optional.empty(), Optional.empty())));
    Rendition it = Rendition.subtitles("subs", "Italiano", Optional.of("it"), false, false, "sub/it/playlist.m3u8");
    MasterPlaylist m = new MasterUpdate(it, List.of(), 0, 3).applyTo(noSubs);
    assertEquals(Optional.of("subs"), m.variants().getFirst().subtitlesGroup());
    assertFalse(m.renditions().getFirst().isDefault(), "default subtitles would show for everyone: only when asked");
    assertEquals(6, m.version());

    Rendition audio = Rendition.audio("audio", "Italiano", Optional.of("it"), false, 2, "audio/it/playlist.m3u8");
    MasterPlaylist withAudio = new MasterUpdate(audio, List.of("mp4a.40.2"), 128_000, 7).applyTo(m);
    assertEquals(1_128_000, withAudio.variants().getFirst().bandwidth());
    assertEquals(OptionalLong.of(928_000), withAudio.variants().getFirst().averageBandwidth());
    assertEquals(List.of("avc1.64001e", "mp4a.40.2"), withAudio.variants().getFirst().codecs());
    assertEquals(7, withAudio.version());
    assertEquals(Rendition.Type.AUDIO, withAudio.renditions().getFirst().type(), "audio goes before subtitles");
  }

  @Test
  void aMediaPlaylistLastsTheSumOfItsSegments() {
    String text = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.000000,\ns0.m4s\n#EXTINF:5.96,\ns1.m4s\n#EXTINF:0.04\ns2.m4s\n#EXT-X-ENDLIST\n";
    assertEquals(java.time.Duration.ofSeconds(12), PlaylistParser.mediaDuration(text));
    assertThrows(PlaylistParseException.class, () -> PlaylistParser.mediaDuration("#EXTM3U\n#EXT-X-ENDLIST\n"));
  }

  @Test
  void aSecondTrackWithTheSameNameGetsANumber() {
    Rendition other = Rendition.audio("audio", "Italiano", Optional.of("it"), false, 2, "audio/it-2/playlist.m3u8");
    MasterPlaylist m = new MasterUpdate(other, List.of("mp4a.40.2"), 128_000, 7).applyTo(movie());
    assertEquals("Italiano 2", m.renditions().get(1).name());
  }

  @Test
  void aFolderInAnotherCaseIsTheSameTrack() {
    Rendition upper = Rendition.audio("audio", "Italiano", Optional.of("it"), true, 2, "audio/IT/playlist.m3u8");
    MasterPlaylist m = new MasterUpdate(upper, List.of("mp4a.40.2"), 128_000, 7).applyTo(movie());
    assertEquals(
        List.of("audio/IT/playlist.m3u8", "sub/it/playlist.m3u8"),
        m.renditions().stream().map(Rendition::uri).toList(),
        "audio/IT and audio/it are one folder on Windows and macOS: replaced, not added");
  }

  @Test
  void aMasterWhoseVariantsUseSeveralGroupsIsNotRewritten() {
    VariantStream aac = movie().variants().get(0);
    VariantStream ec3 =
        new VariantStream(
            "video/720p/playlist.m3u8", 3_000_000, OptionalLong.empty(), List.of("avc1.64001f", "ec-3"), Optional.empty(),
            OptionalDouble.empty(), Optional.of("ec3"), Optional.of("subs"));
    VariantStream none =
        new VariantStream(
            "video/480p/playlist.m3u8", 1_000_000, OptionalLong.empty(), List.of("avc1.64001e"), Optional.empty(),
            OptionalDouble.empty(), Optional.empty(), Optional.of("subs"));
    Rendition english = Rendition.audio("audio", "English", Optional.of("en"), false, 2, "audio/en/playlist.m3u8");
    MasterUpdate update = new MasterUpdate(english, List.of("mp4a.40.2"), 128_000, 7);

    List<Rendition> withEc3 = new java.util.ArrayList<>(movie().renditions());
    withEc3.add(1, Rendition.audio("ec3", "Italiano", Optional.of("it"), true, 6, "audio/it-ec3/playlist.m3u8"));
    MasterPlaylist twoGroups = new MasterPlaylist(7, true, withEc3, List.of(aac, ec3));
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> update.applyTo(twoGroups));
    assertEquals(
        "its variants use different audio groups (\"audio\", \"ec3\"); a track can be added only when all of them use one",
        e.getMessage());

    MasterPlaylist someNone = new MasterPlaylist(7, true, movie().renditions(), List.of(aac, none));
    assertThrows(IllegalArgumentException.class, () -> update.applyTo(someNone), "a variant without audio would gain it");

    // subtitles: every variant uses "subs", so adding one is fine even though audio is mixed
    Rendition fr = Rendition.subtitles("subs", "Français", Optional.of("fr"), false, false, "sub/fr/playlist.m3u8");
    assertEquals(4, new MasterUpdate(fr, List.of(), 0, 3).applyTo(twoGroups).renditions().size());
  }
}
