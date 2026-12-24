package com.metopsis.core;

import java.util.Locale;

/**
 * What a stream is marked as.
 *
 * <p>A minor version may add constants, so a {@code switch} needs a {@code default}.
 */
public enum Disposition {
    /** Players choose this one unless the viewer picks another. */
    DEFAULT,
    /** In another language than the original. */
    DUB,
    /** In the original language. */
    ORIGINAL,
    /** Commentary. */
    COMMENT,
    /** Song lyrics. */
    LYRICS,
    /** Karaoke. */
    KARAOKE,
    /** Subtitles that are shown even when subtitles are off. */
    FORCED,
    /** For viewers who hear badly. */
    HEARING_IMPAIRED,
    /** For viewers who see badly. */
    VISUAL_IMPAIRED,
    /** Sound without voices. */
    CLEAN_EFFECTS,
    /** Cover art. */
    ATTACHED_PIC,
    /** Pictures for a preview at certain times. */
    TIMED_THUMBNAILS,
    /** Sound that doesn't come from the scene itself. */
    NON_DIEGETIC,
    /** Captions, as text for the sound. */
    CAPTIONS,
    /** Descriptions of the picture. */
    DESCRIPTIONS,
    /** Data about the other streams. */
    METADATA,
    /** Only usable together with another stream. */
    DEPENDENT,
    /** A still picture. */
    STILL_IMAGE,
    /** Video with several layers, such as for 3D. */
    MULTILAYER;

    String ffprobeName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
