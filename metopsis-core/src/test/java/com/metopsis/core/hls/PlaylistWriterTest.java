package com.metopsis.core.hls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;

class PlaylistWriterTest {

  @Test
  void writesMasterPlaylistWithAudioAndSubtitleGroups() {
    MasterPlaylist master =
        new MasterPlaylist(
            7,
            true,
            List.of(
                Rendition.audio("audio", "Italian", Optional.of("it"), true, 2, "audio/it/playlist.m3u8"),
                Rendition.audio("audio", "English", Optional.of("en"), false, 2, "audio/en/playlist.m3u8"),
                Rendition.subtitles("subs", "Italian", Optional.of("it"), false, false, "sub/it/playlist.m3u8")),
            List.of(
                new VariantStream(
                    "video/1080p/playlist.m3u8",
                    5_628_000,
                    OptionalLong.of(5_128_000),
                    List.of("avc1.640028", "mp4a.40.2"),
                    Optional.of(new VariantStream.Resolution(1920, 1080)),
                    OptionalDouble.of(23.976023976),
                    Optional.of("audio"),
                    Optional.of("subs"))));

    assertEquals(
        """
        #EXTM3U
        #EXT-X-VERSION:7
        #EXT-X-INDEPENDENT-SEGMENTS

        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Italian",LANGUAGE="it",DEFAULT=YES,AUTOSELECT=YES,CHANNELS="2",URI="audio/it/playlist.m3u8"
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",LANGUAGE="en",DEFAULT=NO,AUTOSELECT=YES,CHANNELS="2",URI="audio/en/playlist.m3u8"
        #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="Italian",LANGUAGE="it",DEFAULT=NO,AUTOSELECT=YES,FORCED=NO,URI="sub/it/playlist.m3u8"

        #EXT-X-STREAM-INF:BANDWIDTH=5628000,AVERAGE-BANDWIDTH=5128000,CODECS="avc1.640028,mp4a.40.2",RESOLUTION=1920x1080,FRAME-RATE=23.976,AUDIO="audio",SUBTITLES="subs"
        video/1080p/playlist.m3u8
        """,
        PlaylistWriter.write(master));
  }

  @Test
  void writesSingleSegmentMediaPlaylist() {
    assertEquals(
        """
        #EXTM3U
        #EXT-X-VERSION:3
        #EXT-X-TARGETDURATION:6
        #EXT-X-MEDIA-SEQUENCE:0
        #EXT-X-PLAYLIST-TYPE:VOD
        #EXTINF:5.250000,
        it.vtt
        #EXT-X-ENDLIST
        """,
        PlaylistWriter.write(MediaPlaylist.singleSegment("it.vtt", Duration.ofMillis(5250))));
  }

  @Test
  void rejectsInconsistentPlaylists() {
    VariantStream orphan =
        new VariantStream("v.m3u8", 1000, OptionalLong.empty(), List.of(), Optional.empty(),
            OptionalDouble.empty(), Optional.of("missing"), Optional.empty());
    assertThrows(IllegalArgumentException.class, () -> new MasterPlaylist(7, true, List.of(), List.of(orphan)));
    assertThrows(IllegalArgumentException.class, () -> new MasterPlaylist(7, true, List.of(), List.of()));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new MasterPlaylist(
                7,
                true,
                List.of(
                    Rendition.audio("a", "One", Optional.empty(), true, 2, "1.m3u8"),
                    Rendition.audio("a", "Two", Optional.empty(), true, 2, "2.m3u8")),
                List.of(new VariantStream("v.m3u8", 1000, OptionalLong.empty(), List.of(), Optional.empty(),
                    OptionalDouble.empty(), Optional.of("a"), Optional.empty()))));
    assertThrows(
        IllegalArgumentException.class,
        () -> PlaylistWriter.write(
            new MasterPlaylist(7, false, List.of(Rendition.audio("a", "Say \"hi\"", Optional.empty(), false, 2, "x")),
                List.of(new VariantStream("v.m3u8", 1000, OptionalLong.empty(), List.of(), Optional.empty(),
                    OptionalDouble.empty(), Optional.of("a"), Optional.empty())))));
  }
}
