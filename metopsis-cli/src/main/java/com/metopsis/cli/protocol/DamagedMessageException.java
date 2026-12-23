package com.metopsis.cli.protocol;

import java.io.IOException;

/** The bytes aren't a message of Metopsis, or not of this version. */
public final class DamagedMessageException extends IOException {

    private static final long serialVersionUID = 1L;

    DamagedMessageException(String what) {
        this(what, null);
    }

    DamagedMessageException(String what, Throwable cause) {
        super("The message is damaged or from another version: it has " + what + ".", cause);
    }
}
