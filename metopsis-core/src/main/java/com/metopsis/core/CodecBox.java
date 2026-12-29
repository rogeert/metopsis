package com.metopsis.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Where the start file of fragmented MP4 describes its picture. A playlist needs that as a name, such as
 * {@code avc1.640028}. FFmpeg only tells it for some codecs, and not always if the picture was copied.
 */
enum CodecBox {
    /** ISO 14496-15, 5.3.3: version, profile, compatibility, level. */
    H264("avcC", 4) {
        @Override
        String nameOf(byte[] box) {
            return String.format(Locale.ROOT, "avc1.%02x%02x%02x", box[1], box[2], box[3]);
        }
    },
    /** ISO 14496-15, 8.3.3 and annex E: version, profile, 4 bytes of compatibility, 6 of constraints, level. */
    H265("hvcC", 13) {
        @Override
        String nameOf(byte[] box) {
            int profile = Byte.toUnsignedInt(box[1]);
            int compatible = 0;
            for (int i = 2; i < 6; i++) {
                compatible = compatible << Byte.SIZE | Byte.toUnsignedInt(box[i]);
            }
            StringBuilder name = new StringBuilder(String.format(Locale.ROOT, "%s.%d.%x.%s%d",
                    VideoTag.H265, profile & 0b1_1111, Integer.reverse(compatible),
                    (profile & 0b10_0000) == 0 ? "L" : "H", Byte.toUnsignedInt(box[12])));
            int end = 12;
            while (end > 6 && box[end - 1] == 0) {
                end--;
            }
            for (int i = 6; i < end; i++) {
                name.append(String.format(Locale.ROOT, ".%x", box[i]));
            }
            return name.toString();
        }
    },
    /** AV1 in ISO media files, 2.3.3 and 5: version, profile and level, flags. */
    AV1("av1C", 3) {
        @Override
        String nameOf(byte[] box) {
            int profileAndLevel = Byte.toUnsignedInt(box[1]);
            boolean isHighTier = (box[2] & 0b1000_0000) != 0;
            boolean hasMoreBits = (box[2] & 0b0100_0000) != 0;
            boolean hasTwelveBits = (box[2] & 0b0010_0000) != 0;
            return String.format(Locale.ROOT, "av01.%d.%02d%s.%02d", profileAndLevel >> 5, profileAndLevel & 0b1_1111,
                    isHighTier ? "H" : "M", !hasMoreBits ? 8 : hasTwelveBits ? 12 : 10);
        }
    };

    private final String type;
    private final int length;

    CodecBox(String type, int length) {
        this.type = type;
        this.length = length;
    }

    /** @param box at least as many bytes as this box needs, without its header */
    abstract String nameOf(byte[] box);

    /** The name of the codec in a start file. Empty if it has no such picture, for example only sound. */
    static Optional<String> nameIn(Path startFile) throws IOException {
        byte[] bytes = Files.readAllBytes(startFile);
        return Stream.of(values()).flatMap(box -> box.nameFrom(bytes).stream()).findFirst();
    }

    private Optional<String> nameFrom(byte[] file) {
        // Has one character for each byte.
        int found = new String(file, StandardCharsets.ISO_8859_1).indexOf(type);
        int start = found + type.length();
        return found < 0 || start + length > file.length
                ? Optional.empty() : Optional.of(nameOf(Arrays.copyOfRange(file, start, start + length)));
    }
}
