package com.metopsis.core;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/** Why a run can't write to a folder, for people. Then nothing in it has changed. */
final class UnusableFolderException extends Exception {

    private static final long serialVersionUID = 1L;

    UnusableFolderException(String message, Throwable cause) {
        super(message, cause);
    }

    /** Why the system refused something while the folder was made ready. */
    static UnusableFolderException because(IOException problem, Path folder) {
        return new UnusableFolderException(switch (problem) {
            case FileAlreadyExistsException e -> "\"" + e.getFile() + "\" was just made by someone else. Only one run can"
                    + " write to a folder, so choose another one.";
            case NoSuchFileException _ -> "The folder \"" + folder + "\" can't be made, because the one around it is"
                    + " missing. Make that first.";
            default -> "The folder \"" + folder + "\" can't be used: " + problem
                    + ". Check that this program may write there, and that no other program uses it.";
        }, problem);
    }
}
