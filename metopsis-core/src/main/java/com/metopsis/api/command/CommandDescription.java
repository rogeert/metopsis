package com.metopsis.api.command;

import lombok.NonNull;

import java.util.Map;

/**
 * Represents a human-readable description of a command.
 * Implementations may provide localized or dynamic descriptions.
 */
public interface CommandDescription {

    /**
     * Returns the description text for a command.
     *
     * @return human-readable description
     */
    String getDescription();

    /**
     * Returns a map containing additional data related to the command.
     * This can include metadata, parameters, or any other relevant information.
     *
     * @return a map of key-value pairs with additional command data
     */
    Map<String, Object> getDataMap();

    /**
     * Adds a key-value pair to the command's data map.
     * If the key already exists, the value will be updated.
     *
     * @param key   the key for the data entry (must not be null)
     * @param value the value associated with the key (must not be null)
     */
    default void addData(@NonNull String key, @NonNull Object value){
        getDataMap().put(key, value);
    }

    /**
     * Adds multiple key-value pairs to the command's data map.
     * If a key already exists, its value will be updated.
     *
     * @param data a map of key-value pairs to add (must not be null)
     */
    default void addData(@NonNull Map<String, Object> data) {
        data.forEach(this::addData);
    }

    /**
     * Removes a key-value pair from the command's data map.
     * If the key does not exist, no action is taken.
     *
     * @param key the key to remove (must not be null)
     */
    default void removeData(@NonNull String key) {
        getDataMap().remove(key);
    }
}
