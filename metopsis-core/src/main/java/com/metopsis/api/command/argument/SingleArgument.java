package com.metopsis.api.command.argument;

/**
 * Represents a single, keyless command argument (e.g., an input file path or a lone value).
 */
public class SingleArgument implements CommandArgument {

    private final String value;

    private SingleArgument(String value) {
        this.value = value;
    }

    /**
     * Factory method to create a SingleArgument.
     *
     * @param value the value for the argument
     * @return a new SingleArgument
     */
    public static SingleArgument of(String value) {
        return new SingleArgument(value);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getValue() {
        return value;
    }
}
