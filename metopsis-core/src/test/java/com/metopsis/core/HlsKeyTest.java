package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HlsKeyTest {

    private static final byte[] BYTES = HexFormat.of().parseHex("000102030405060708090a0b0c0d0e0f");

    @ParameterizedTest
    @ValueSource(strings = {"https://example.com/keys/7?a=b,c", "/keys/7", "app-keys://7"})
    void takesAddressesThatDoNotDependOnTheFolder(String address) {
        assertThat(HlsKey.of(BYTES, address).address()).isEqualTo(address);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "keys/7", "https://example.com/a b", "/a\"b", "/a\nb", "https://[", "/a\u0085b",
            "/a\u00a0b", "/a\u2028b"})
    void refusesAddressesThatPlayersCannotUse(String address) {
        assertThatIllegalArgumentException().isThrownBy(() -> HlsKey.of(BYTES, address))
                .withMessageContaining("Players can't use");
    }

    @Test
    void refusesOtherLengths() {
        assertThatIllegalArgumentException().isThrownBy(() -> HlsKey.of(new byte[32], "/keys/7"))
                .withMessageContaining("must have 16 bytes, but has 32");
    }

    @Test
    void neverShowsTheKey() {
        HlsKey key = HlsKey.of(BYTES, "/keys/7");
        key.bytes()[0] = 9;

        assertThat(key).hasToString("HLS key at /keys/7").isEqualTo(HlsKey.of(BYTES, "/keys/7"))
                .hasSameHashCodeAs(HlsKey.of(BYTES, "/keys/7")).isNotEqualTo(HlsKey.of(BYTES, "/keys/8"));
        assertThat(key.bytes()).isEqualTo(BYTES);
        assertThat(HlsKey.random("/keys/7")).isNotEqualTo(HlsKey.random("/keys/7"));
    }
}
