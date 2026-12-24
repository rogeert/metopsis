package com.metopsis.core;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** The times in a fragmented MP4 file with one track, as they are in its bytes. */
final class Mp4Times {

    private static final int VERSION_AND_FLAGS = 4;
    private static final int EMPTY_EDIT = -1;

    private final String names;
    private final ByteBuffer bytes;

    private Mp4Times(byte[] content) {
        names = new String(content, StandardCharsets.ISO_8859_1);
        bytes = ByteBuffer.wrap(content);
    }

    static Mp4Times read(Path file) throws IOException {
        return new Mp4Times(Files.readAllBytes(file));
    }

    /** The units per second. */
    int timescale() {
        int box = find("mdhd");
        return bytes.getInt(box + VERSION_AND_FLAGS + 2 * timeSize(box));
    }

    /** When the first segment starts, in units. */
    long decodeTime() {
        int box = find("tfdt");
        return time(box, box + VERSION_AND_FLAGS);
    }

    /** Whether the track begins with nothing for a while. */
    boolean hasEmptyEdit() {
        if (!names.contains("elst")) {
            return false;
        }
        int box = find("elst");
        int count = bytes.getInt(box + VERSION_AND_FLAGS);
        int first = box + VERSION_AND_FLAGS + Integer.BYTES;
        int entrySize = 2 * timeSize(box) + Integer.BYTES;
        for (int i = 0; i < count; i++) {
            if (time(box, first + i * entrySize + timeSize(box)) == EMPTY_EDIT) {
                return true;
            }
        }
        return false;
    }

    /** Where the content of a box starts. */
    private int find(String box) {
        int name = names.indexOf(box);
        if (name < 0) {
            throw new IllegalStateException("There is no " + box + " box.");
        }
        return name + box.length();
    }

    private long time(int box, int position) {
        return timeSize(box) == Long.BYTES ? bytes.getLong(position) : bytes.getInt(position);
    }

    /** Version 1 has times of 64 bits. */
    private int timeSize(int box) {
        return bytes.get(box) == 1 ? Long.BYTES : Integer.BYTES;
    }
}
