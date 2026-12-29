package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CodecBoxTest {

    @TempDir
    private Path folder;

    @ParameterizedTest
    @CsvSource({
        "avcC, 01640028ffe1, avc1.640028",
        "avcC, 0142c00cffe1, avc1.42c00c",
        "hvcC, 01016000000090000000000078f0, hvc1.1.6.L120.90",
        "hvcC, 0121600000009000000000005df0, hvc1.1.6.H93.90",
        "hvcC, 0102200000000000000000005df0, hvc1.2.4.L93",
        "hvcC, 01016000000090800000000078f0, hvc1.1.6.L120.90.80",
        "av1C, 81000c00, av01.0.00M.08",
        "av1C, 8108cc00, av01.0.08H.10",
        "av1C, 81286c00, av01.1.08M.12",
        "av1C, 81, ",
        "mp4a, 01640028ffe1, "
    })
    void namesTheCodec(String type, String content, String name) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.writeBytes(new byte[] {(byte) 0xC3, 0, 0, 0, 20});
        bytes.writeBytes(type.getBytes(StandardCharsets.US_ASCII));
        bytes.writeBytes(HexFormat.of().parseHex(content));
        Path file = Files.write(folder.resolve("init.mp4"), bytes.toByteArray());

        assertThat(CodecBox.nameIn(file).orElse(null)).isEqualTo(name);
    }
}
