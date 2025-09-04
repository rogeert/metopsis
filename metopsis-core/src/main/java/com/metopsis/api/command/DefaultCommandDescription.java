package com.metopsis.api.command;

import lombok.Builder;
import lombok.Singular;

import java.util.Map;

/**
 * Default implementation of the CommandDescription interface.
 * This class provides a basic description for commands when no specific details are provided.
 * It can be used as a fallback or default description in various command implementations.
 *
 * @since 1.0.0
 */
@Builder
public class DefaultCommandDescription implements CommandDescription {

    private String description;

    @Singular("datum")
    private final Map<String, Object> data;

    /**
     * Returns the description text for a command.
     * This method provides a human-readable description of the command, which can be used for documentation or display purposes.
     *
     * @return a string containing the command description
     */
    @Override
    public String getDescription() {
        return description;
    }

    /**
     * Returns the data map containing additional information about the command.
     * This map can be used to store key-value pairs related to the command's execution or metadata.
     *
     * @return a map of key-value pairs with additional command data
     */
    @Override
    public Map<String, Object> getDataMap() {
        return data;
    }
}