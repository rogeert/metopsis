package com.metopsis.cli.service;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.Locale;

/** The few things that Java itself can't ask the operating system for. */
@SuppressWarnings("restricted") // The start script allows native access.
final class OperatingSystem {

    private static final int ROOT = 0;
    private static final FunctionDescriptor RETURNS_INT = FunctionDescriptor.of(ValueLayout.JAVA_INT);

    private OperatingSystem() {}

    static boolean isWindows() {
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    /** Whether this process may do more than an ordinary program of the user. */
    static boolean hasAdministratorRights() {
        return isWindows()
                ? call(SymbolLookup.libraryLookup("shell32", Arena.global()), "IsUserAnAdmin") != 0
                : call(Linker.nativeLinker().defaultLookup(), "geteuid") == ROOT;
    }

    /**
     * Leaves the terminal that this process was started from, so that Ctrl+C there doesn't reach it. On Windows it
     * belongs to none, because it is started without a console.
     */
    static void leaveTerminal() {
        if (!isWindows()) {
            // Fails only if this process already leads a group, and then it is on its own anyway.
            call(Linker.nativeLinker().defaultLookup(), "setsid");
        }
    }

    private static int call(SymbolLookup library, String function) {
        MethodHandle handle = Linker.nativeLinker().downcallHandle(library.findOrThrow(function), RETURNS_INT);
        try {
            return (int) handle.invokeExact();
        } catch (Throwable e) {
            throw new IllegalStateException("The operating system doesn't answer: " + function, e);
        }
    }
}
