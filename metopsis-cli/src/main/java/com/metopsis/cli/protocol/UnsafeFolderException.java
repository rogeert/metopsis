package com.metopsis.cli.protocol;

import java.io.IOException;
import java.nio.file.Path;

/** Others can enter the folder of the service, or it isn't a folder of the user. */
public final class UnsafeFolderException extends IOException {

    private static final long serialVersionUID = 1L;

    UnsafeFolderException(Path folder) {
        super(folder.toString());
    }
}
