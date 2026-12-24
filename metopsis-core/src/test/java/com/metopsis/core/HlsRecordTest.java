package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.core.HlsLayout.Content;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What a damaged list does is in {@link HlsFolderTest}. */
class HlsRecordTest {

    private static final HlsRecord RECORD = new HlsRecord(Collections.unmodifiableMap(new TreeMap<>(
            Map.of("audio/en", Content.MEDIA, "subtitles/en", Content.SUBTITLES, "video/720p", Content.MEDIA))));

    @TempDir
    private Path folder;

    /** Packages with these lines exist, so they may never change. */
    @Test
    void writesTheseLines() {
        assertThat(RECORD.lines()).containsExactly(
                "# Metopsis HLS package 1, checksum 98b17d78",
                "# media audio/en",
                "# subtitles subtitles/en",
                "# media video/720p");
    }

    @Test
    void readsWhatItWrote() throws Exception {
        RECORD.write(folder);
        assertThat(HlsRecord.in(folder.resolve("metopsis.package"))).contains(RECORD);
        assertThat(folder.resolve("metopsis.package.new")).doesNotExist();
    }

    @Test
    void isEmptyWithoutAList() throws Exception {
        Path playlist = Files.writeString(folder.resolve("master.m3u8"), "#EXTM3U\n# media video/720p\n");
        assertThat(HlsRecord.in(playlist)).isEmpty();
    }
}
