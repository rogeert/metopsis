package com.metopsis.cli;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;

/** What the program knows about itself. */
public final class Program {

    /** The version, such as {@code 0.1.0}. */
    public static final String VERSION = readVersion();

    private static final String PROPERTIES = "program.properties";

    private Program() {}

    private static String readVersion() {
        try (InputStream in = Program.class.getResourceAsStream(PROPERTIES)) {
            Properties properties = new Properties();
            properties.load(in);
            return properties.getProperty("version");
        } catch (IOException e) {
            throw new UncheckedIOException("The program is incomplete: " + PROPERTIES + " can't be read.", e);
        }
    }
}
