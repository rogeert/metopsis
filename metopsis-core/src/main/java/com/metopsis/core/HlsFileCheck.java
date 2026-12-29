package com.metopsis.core;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Checks what FFmpeg wrote for a track. FFmpeg 6.1 ends as if all went well when it can't write a segment, for example
 * because the disk was full for a moment.
 */
final class HlsFileCheck {

    private static final String END = "#EXT-X-ENDLIST";
    private static final String TAG_START = "#";

    /** A part of an MP4 file starts with its length and its type, 4 bytes each. */
    private static final int BOX_START = 8;

    /** Says that the length comes behind the type, with 8 bytes. */
    private static final int LONG_BOX = 1;
    private static final int LONG_BOX_START = BOX_START + Long.BYTES;

    private static final int PACKET = 188;
    private static final byte PACKET_START = 0x47;

    private HlsFileCheck() {}

    /**
     * Checks a track before it is encrypted.
     *
     * @param track the folder, relative to the package
     * @throws FFmpegRun.UnfinishedException if a file isn't complete
     */
    static void requireComplete(Path folder, String track, HlsSegmentFormat format)
            throws IOException, FFmpegRun.UnfinishedException {
        Path files = folder.resolve(track);
        require(Files.size(files.resolve(HlsLayout.CODEC_FILE)) > 0, track, HlsLayout.CODEC_FILE);
        List<String> playlist = Files.readAllLines(files.resolve(HlsLayout.PLAYLIST));
        require(!playlist.isEmpty() && playlist.getLast().equals(END), track, HlsLayout.PLAYLIST);
        List<String> segments =
                playlist.stream().filter(line -> !line.isBlank() && !line.startsWith(TAG_START)).toList();
        if (format == HlsSegmentFormat.FMP4 && !segments.isEmpty()) {
            require(isComplete(files.resolve(HlsLayout.START_FILE), format), track, HlsLayout.START_FILE);
        }
        for (String segment : segments) {
            require(isComplete(files.resolve(segment), format), track, segment);
        }
    }

    private static void require(boolean isComplete, String track, String file) throws FFmpegRun.UnfinishedException {
        if (!isComplete) {
            throw new FFmpegRun.UnfinishedException("FFmpeg could not write \"" + HlsLayout.address(track, file)
                    + "\" completely, so the package can't be played. The disk was probably full.\nCheck the free"
                    + " space, then run it again.", null);
        }
    }

    private static boolean isComplete(Path file, HlsSegmentFormat format) throws IOException {
        if (!Files.exists(file)) {
            return false;
        }
        try (SeekableByteChannel channel = Files.newByteChannel(file)) {
            return channel.size() > 0 && switch (format) {
                case FMP4 -> hasWholeBoxes(channel);
                case MPEG_TS -> hasWholePackets(channel);
            };
        }
    }

    /** Reads only the start of each. */
    private static boolean hasWholeBoxes(SeekableByteChannel file) throws IOException {
        long position = 0;
        while (position < file.size()) {
            long length = Integer.toUnsignedLong(read(file, position, Integer.BYTES).getInt());
            long shortest = BOX_START;
            if (length == LONG_BOX) {
                length = read(file, position + BOX_START, Long.BYTES).getLong();
                shortest = LONG_BOX_START;
            }
            if (length < shortest || length > file.size() - position) {
                return false;
            }
            position += length;
        }
        return true;
    }

    /** If something is missing in the middle, the last packet doesn't start where it should. */
    private static boolean hasWholePackets(SeekableByteChannel file) throws IOException {
        return file.size() % PACKET == 0
                && read(file, file.size() - PACKET, Byte.BYTES).get() == PACKET_START;
    }

    /** With zeros where the file has ended. No part can have such a length. */
    private static ByteBuffer read(SeekableByteChannel file, long position, int bytes) throws IOException {
        ByteBuffer read = ByteBuffer.allocate(bytes);
        file.position(position);
        while (read.hasRemaining() && file.read(read) >= 0) {}
        return read.rewind();
    }
}
