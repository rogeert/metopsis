package com.metopsis.core;

import java.io.IOException;
import java.nio.file.Path;

/** Another program that tries to write to the folder of a package. */
final class LockingHost {

    static final String LOCKED = "locked";
    static final String REFUSED = "refused";

    private LockingHost() {}

    /** @param args the folder */
    public static void main(String[] args) throws IOException {
        try (HlsFolderLock _ = HlsFolderLock.take(Path.of(args[0]))) {
            System.out.println(LOCKED);
        } catch (HlsFolder.UnusableException e) {
            System.out.println(REFUSED);
        }
    }
}
