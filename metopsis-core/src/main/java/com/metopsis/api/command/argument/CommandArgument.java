package com.metopsis.api.command.argument;

/**
 * Marker interface for a command argument that can render itself as a value to be passed
 * to a command-line invocation (e.g., FFmpeg/FFprobe).
 */
public interface CommandArgument {
    /**
     * Returns the string value of this argument as it should appear in the command line.
     *
     * @return argument value
     */
    String getValue();
}
