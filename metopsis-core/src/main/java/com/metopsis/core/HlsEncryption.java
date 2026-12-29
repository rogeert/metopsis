package com.metopsis.core;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.crypto.Cipher;
import javax.crypto.CipherOutputStream;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encrypts the segments of a track after FFmpeg has made them, because FFmpeg can only do that for MPEG-TS. The way is
 * the one of RFC 8216 that players know best: each file as a whole, with AES-128 in CBC mode.
 */
record HlsEncryption(HlsKey key) {

    private static final String CIPHER = "AES/CBC/PKCS5Padding";
    private static final String ALGORITHM = "AES";
    private static final int BLOCK = 16;

    private static final String KEY = "#EXT-X-KEY:";
    private static final String METHOD = "METHOD";
    private static final String AES_128 = "AES-128";
    private static final String ADDRESS = "URI";
    private static final String SEGMENT = "#EXTINF:";
    private static final String TAG_START = "#";
    private static final String FIRST_NUMBER = "#EXT-X-MEDIA-SEQUENCE:";
    private static final String UNFINISHED = ".tmp";
    private static final String LINE_BREAK = "\n";

    /** Whether the segments in a finished folder are encrypted. */
    static boolean isIn(Path folder) throws IOException {
        Path playlist = folder.resolve(HlsLayout.PLAYLIST);
        return Files.exists(playlist) && Files.readString(playlist).lines().anyMatch(line -> line.startsWith(KEY));
    }

    /**
     * Encrypts all segments in a folder. The key comes behind the start file in the playlist, so that one stays as it
     * is. It has nothing of the film.
     *
     * @param isAbandoned asked before each segment
     * @throws FFmpegRun.AbandonedException if it gave up. Then some segments are readable
     */
    void encrypt(Path folder, BooleanSupplier isAbandoned) throws IOException, FFmpegRun.AbandonedException {
        Path playlist = folder.resolve(HlsLayout.PLAYLIST);
        List<String> lines = new ArrayList<>();
        long number = 0;
        boolean hasKey = false;
        for (String line : Files.readAllLines(playlist)) {
            if (line.startsWith(FIRST_NUMBER)) {
                number = Long.parseLong(line.substring(FIRST_NUMBER.length()).strip());
            } else if (line.startsWith(SEGMENT) && !hasKey) {
                lines.add(new HlsTag(KEY).plain(METHOD, AES_128).quoted(ADDRESS, key.address()).toString());
                hasKey = true;
            } else if (!line.isBlank() && !line.startsWith(TAG_START)) {
                if (isAbandoned.getAsBoolean()) {
                    throw new FFmpegRun.AbandonedException();
                }
                encrypt(folder.resolve(line), number);
                number++;
            }
            lines.add(line);
        }
        Path unfinished = folder.resolve(HlsLayout.PLAYLIST + UNFINISHED);
        Files.writeString(unfinished, String.join(LINE_BREAK, lines) + LINE_BREAK);
        replace(playlist, unfinished);
    }

    private void encrypt(Path segment, long number) throws IOException {
        Path unfinished = segment.resolveSibling(segment.getFileName() + UNFINISHED);
        try (OutputStream out = new CipherOutputStream(Files.newOutputStream(unfinished), cipherFor(number))) {
            Files.copy(segment, out);
        }
        replace(segment, unfinished);
    }

    private static void replace(Path file, Path by) throws IOException {
        Files.move(by, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Players start with the number of the segment, unless the playlist says something else. */
    private Cipher cipherFor(long number) {
        try {
            Cipher cipher = Cipher.getInstance(CIPHER);
            byte[] start = ByteBuffer.allocate(BLOCK).putLong(BLOCK - Long.BYTES, number).array();
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key.bytes(), ALGORITHM), new IvParameterSpec(start));
            return cipher;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Every Java has AES-128, but this one doesn't.", e);
        }
    }
}
