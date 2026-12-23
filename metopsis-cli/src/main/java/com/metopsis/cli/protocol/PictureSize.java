package com.metopsis.cli.protocol;

/** How large an encoded picture may be. */
public enum PictureSize {
    /** As large as the original. */
    ORIGINAL,
    /** The shorter side has at most 720 pixels. Smaller pictures stay as they are. */
    PHONE
}
