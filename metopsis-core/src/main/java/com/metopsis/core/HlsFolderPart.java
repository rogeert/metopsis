package com.metopsis.core;

import java.util.Locale;

/**
 * What Metopsis fills into the folders of an {@link HlsPackage}, such as in {@code "sound/" + HlsFolderPart.LANGUAGE}.
 * In text from a form, the same is written {@code sound/{language}}.
 *
 * <p>A minor version may add constants, so a {@code switch} needs a {@code default}.
 */
public enum HlsFolderPart {
    /** The size of the picture, such as {@code 720p}. */
    QUALITY,
    /** The language of the track, such as {@code en} or {@code pt-br}; {@code und} if the film doesn't tell. */
    LANGUAGE,
    /** The position in the film among the tracks of its type that a package can have, counted from 1. */
    NUMBER;

    private final String placeholder = "{" + name().toLowerCase(Locale.ROOT) + "}";

    /** As it is written in a pattern, such as <code>{language}</code>. */
    @Override
    public String toString() {
        return placeholder;
    }
}
