package com.metopsis.cli.menu;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Recognises the old console window of Windows, whose fonts lack many signs. */
@SuppressWarnings("restricted") // The start script allows native access.
final class WindowsConsole {

    /** The window class of the old console. Newer terminals only have a hidden stand-in with another class. */
    private static final String OLD_CONSOLE = "ConsoleWindowClass";
    private static final int LONGEST_NAME = 256;

    private WindowsConsole() {}

    static boolean isWindows() {
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    /** Only for Windows. */
    static boolean isOld() {
        Linker linker = Linker.nativeLinker();
        try (Arena arena = Arena.ofConfined()) {
            MethodHandle consoleWindow = linker.downcallHandle(
                    SymbolLookup.libraryLookup("kernel32", arena).findOrThrow("GetConsoleWindow"),
                    FunctionDescriptor.of(ValueLayout.ADDRESS));
            MethodHandle className = linker.downcallHandle(
                    SymbolLookup.libraryLookup("user32", arena).findOrThrow("GetClassNameW"),
                    FunctionDescriptor.of(
                            ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
            MemorySegment window = (MemorySegment) consoleWindow.invokeExact();
            MemorySegment name = arena.allocate(ValueLayout.JAVA_CHAR, LONGEST_NAME);
            int length = (int) className.invokeExact(window, name, LONGEST_NAME);
            return length > 0 && name.getString(0, StandardCharsets.UTF_16LE).equals(OLD_CONSOLE);
        } catch (Throwable e) {
            // Only the signs depend on it, and --ascii can still be given.
            return false;
        }
    }
}
