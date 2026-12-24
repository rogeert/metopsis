package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.metopsis.core.HlsFolderPattern.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Which folders a caller can ask for. */
class HlsFolderPatternTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "sound", "{language}", "a/b/c/{number}", "Sound-1.0/{language}-{number}", "{language}{number}", "company",
        "a/master.m3u8", "com10", "nullify/con-1", "a..b"
    })
    void takesPatterns(String pattern) {
        assertThat(HlsFolderPattern.of(Kind.AUDIO, pattern).text()).isEqualTo(pattern);
        assertThat(HlsFolderPattern.of(Kind.SUBTITLES, pattern).text()).isEqualTo(pattern);
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '`', value = {
        "``, can't be used. Names", "../x, can't be used. Names", "x/.., can't be used. Names",
        "., can't be used. Names", "/x, can't be used. Names", "x/, can't be used. Names",
        "a//b, can't be used. Names", "C:, can't be used. Names", "a\\b, can't be used. Names",
        "a b, can't be used. Names", "100%, can't be used. Names", "ton\u00e9, can't be used. Names",
        "x., can't be used. Names", ".x, can't be used. Names", "{language, can't be used. Names",
        "a}, can't be used. Names", "x/{title}, have {title}", "{Language}, have {Language}", "{}, have {}",
        "{quality}, have {quality}", "nul/{language}, reserves the name \"nul\"",
        "a/COM1.txt, reserves the name \"COM1.txt\"", "metopsis.lock/a, is something else in a package",
        "Metopsis.replaced-1, Metopsis itself needs names that begin with",
        "Master.M3U8/a, is something else in a package",
        "metopsis.added, is something else in a package"
    })
    void refusesPatterns(String pattern, String reason) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> HlsFolderPattern.of(Kind.AUDIO, pattern))
                .withMessageStartingWith("The audio folders \"" + pattern + "\" ")
                .withMessageContaining(reason);
    }

    @Test
    void needsAFolderForEachPictureSize() {
        assertThat(HlsFolderPattern.of(Kind.VIDEO, "x/{quality}").folderOf(HlsSize.P2160)).isEqualTo("x/2160p");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> HlsFolderPattern.of(Kind.VIDEO, "video"))
                .withMessageContaining("need {quality}");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> HlsFolderPattern.of(Kind.VIDEO, "{quality}/{language}"))
                .withMessageContaining("Use {quality}.");
    }

    @Test
    void refusesVeryLongNames() {
        assertThat(HlsFolderPattern.of(Kind.AUDIO, "a".repeat(100))).isNotNull();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> HlsFolderPattern.of(Kind.AUDIO, "a".repeat(101)))
                .withMessageContaining("more than 100 characters");
    }

    @Test
    void writesPartsAsInAForm() {
        assertThat("video/" + HlsFolderPart.QUALITY).isEqualTo("video/{quality}");
        assertThat(HlsFolderPart.values()).extracting(HlsFolderPart::toString)
                .containsExactly("{quality}", "{language}", "{number}");
    }
}
