package com.metopsis.api.command.argument;

/**
 * Represents a command argument expressed as a key-value pair (e.g., -c:v libx264).
 */
public interface KeyValueArgument extends CommandArgument {
    /**
     * Returns the key portion of the argument (e.g., -c:v).
     *
     * @return argument key
     */
    String getKey();
}
