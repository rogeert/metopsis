package com.metopsis.api.command.argument;

import lombok.NonNull;

/**
 * Represents a generic key-value argument where both key and value are provided at runtime.
 * Useful for advanced or less common FFmpeg/FFprobe flags.
 */
public class CustomKeyValueArgument implements KeyValueArgument {

    private final String key;
    private final String value;

    private CustomKeyValueArgument(String key, String value) {
        this.key = key;
        this.value = value;
    }

    /**
     * Factory method to create a CustomKeyValueArgument.
     *
     * @param key the argument key (e.g., -c:v)
     * @param value the argument value (e.g., libx264)
     * @return a new CustomKeyValueArgument
     */
    public static CustomKeyValueArgument of(
            @NonNull String key,
            @NonNull String value) {
        return new CustomKeyValueArgument(key, value);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getKey() {
        return key;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getValue() {
        return value;
    }

    /**
     * Builder for constructing a CustomKeyValueArgument using a fluent API.
     */
    public static class Builder {
        private String key;
        private String value;

        /**
         * Sets the argument key.
         *
         * @param key the argument key
         * @return this builder
         */
        public Builder key(String key) {
            this.key = key;
            return this;
        }

        /**
         * Sets the argument value.
         *
         * @param value the argument value
         * @return this builder
         */
        public Builder value(String value) {
            this.value = value;
            return this;
        }

        /**
         * Builds the CustomKeyValueArgument.
         *
         * @return a new CustomKeyValueArgument instance
         */
        public CustomKeyValueArgument build() {
            return CustomKeyValueArgument.of(key, value);
        }
    }
}
