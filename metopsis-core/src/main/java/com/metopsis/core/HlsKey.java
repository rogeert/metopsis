package com.metopsis.core;

import java.net.URI;
import java.net.URISyntaxException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.regex.Pattern;

/**
 * The key of an encrypted {@link HlsPackage}, and the address where players get it.
 *
 * <pre>{@code
 * HlsKey key = HlsKey.random("https://example.com/keys/holiday");
 * save(key.bytes());
 * ffmpeg.run(HlsPackage.of(film, Path.of("holiday-stream")).encryptedWith(key));
 * }</pre>
 *
 * <p>The address must answer with the 16 bytes of the key, and nothing else. Who may have them is up to your server:
 * everyone who gets the key can play and copy the film. Metopsis doesn't store the key and never logs it.
 */
public final class HlsKey {

    private static final int LENGTH = 16;
    private static final String FROM_THE_SERVER = "/";

    /** They would end the address in a playlist. */
    private static final Pattern NOT_IN_PLAYLISTS = Pattern.compile("[\"\\s\\p{Cntrl}]");

    private final byte[] bytes;
    private final String address;

    private HlsKey(byte[] bytes, String address) {
        this.bytes = bytes;
        this.address = address;
    }

    /**
     * Makes a new key. Save its {@link #bytes()}, or nobody can play the package.
     *
     * @param address as for {@link #of}
     */
    public static HlsKey random(String address) {
        byte[] bytes = new byte[LENGTH];
        new SecureRandom().nextBytes(bytes);
        return of(bytes, address);
    }

    /**
     * Uses a key that you have.
     *
     * @param bytes 16 of them, for AES-128
     * @param address where players get the key: complete, such as {@code https://example.com/keys/7}, or from the root
     *     of the server that has the playlists, such as {@code /keys/7}
     * @throws IllegalArgumentException if there aren't 16 bytes, or if players couldn't use the address
     */
    public static HlsKey of(byte[] bytes, String address) {
        if (bytes.length != LENGTH) {
            throw new IllegalArgumentException("The key must have " + LENGTH + " bytes, but has " + bytes.length + ".");
        }
        if (NOT_IN_PLAYLISTS.matcher(address).find() || !isComplete(address)) {
            throw new IllegalArgumentException("Players can't use \"" + address + "\" as the address of the key. It must"
                    + " start with a protocol or \"/\", such as https://example.com/keys/7 or /keys/7, and have no spaces"
                    + " or quotes.");
        }
        return new HlsKey(bytes.clone(), address);
    }

    /** Otherwise each track would look for it in its own folder. */
    private static boolean isComplete(String address) {
        try {
            return address.startsWith(FROM_THE_SERVER) || new URI(address).isAbsolute();
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /** What the address must answer with. */
    public byte[] bytes() {
        return bytes.clone();
    }

    /** Where players get the key. */
    public String address() {
        return address;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof HlsKey key && address.equals(key.address) && MessageDigest.isEqual(bytes, key.bytes);
    }

    @Override
    public int hashCode() {
        return 31 * address.hashCode() + Arrays.hashCode(bytes);
    }

    /** Without the key itself, so that it doesn't get into logs. */
    @Override
    public String toString() {
        return "HLS key at " + address;
    }
}
