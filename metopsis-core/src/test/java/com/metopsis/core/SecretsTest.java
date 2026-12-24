package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SecretsTest {

    @ParameterizedTest
    @CsvSource(quoteCharacter = '`', textBlock = """
            http://me:geheim@host:9/a.m3u8?token=geheim&id=5, http://***@host:9/a.m3u8?token=***&id=***
            Opening 'http://me:p@ss@host/a.ts?sig=geheim' for reading, Opening 'http://***@host/a.ts?sig=***' for reading
            crypto+https://host/a.ts?geheim, crypto+https://host/a.ts?***
            srt://host:9000?passphrase=geheim&mode=caller, srt://host:9000?passphrase=***&mode=***
            http://me:geh'eim@host/a.mp4?token=geh'eim, http://***@host/a.mp4?token=***
            http://host/http://a:b@c/d, http://host/http://***@c/d
            http://host/a?u=http://a:b@c&d=e end, http://host/a?u=***&d=*** end
            http://a:b@c?, http://***@c?
            a http://a@b/c and http://d:e@f/g?h=i j, a http://***@b/c and http://***@f/g?h=*** j
            """)
    void hidesLoginsAndValues(String text, String shown) {
        assertThat(Secrets.hide(text)).isEqualTo(shown);
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '`', textBlock = """
            C:/what?is=this.mp4
            http://host/film.mp4
            mail me@example.org
            File 'a?b=c' at 50% of http://host/x
            """)
    void leavesOtherTextAlone(String text) {
        assertThat(Secrets.hide(text)).isEqualTo(text);
    }

    @Test
    void hidesTheValuesOfSecretOptions() {
        assertThat(Secrets.hideInCommandLine(List.of(
                        "ffmpeg", "-headers", "Authorization: geheim", "-cookies", "a=b", "-decryption_key", "a",
                        "-encryption_key", "b", "-passphrase", "c", "-i", "https://host/?a=b")))
                .containsExactly("ffmpeg", "-headers", "***", "-cookies", "***", "-decryption_key",
                        "***", "-encryption_key", "***", "-passphrase", "***", "-i", "https://host/?a=***");
    }

    @ParameterizedTest
    @ValueSource(strings = {"a", "://", "a://b/", "a:"})
    @Timeout(5)
    void isFastForVeryLongLines(String part) {
        String line = "http://" + part.repeat(200_000);

        assertThat(Secrets.hide(line)).isEqualTo(line);
    }
}
