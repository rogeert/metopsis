package com.metopsis.properties.config.source;

import com.metopsis.properties.config.exception.ConfigurationBindingException;
import org.apache.commons.io.IOUtils;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.Properties;

public class ConfigSourceLoader {
    private static final List<String> DEFAULT_CONFIG_FILES = List.of(
            "application.yml",
            "application.yaml",
            "application.properties"
    );

    public Map<String, String> loadFrom(String resourcePath) {
        InputStream inputStream =
                getClass().getClassLoader().getResourceAsStream(resourcePath);
        if (inputStream == null) {
            throw new ConfigurationBindingException(
                    "Resource not found on classpath: " + resourcePath,
                    null
            );
        }

        try {
            if (
                    resourcePath.endsWith(".yml") || resourcePath.endsWith(".yaml")
            ) {
                return new YamlConfigSource().load(inputStream);
            } else if (resourcePath.endsWith(".properties")) {
                Properties properties = new Properties();
                properties.load(inputStream);
                return (Map) properties;
            } else {
                throw new ConfigurationBindingException(
                        "Unsupported file type: " + resourcePath,
                        null
                );
            }
        } catch (IOException e) {
            throw new ConfigurationBindingException(
                    "Failed to load config file: " + resourcePath,
                    e
            );
        } finally {
            IOUtils.closeQuietly(inputStream);
        }
    }

    public String findDefaultConfigFile() {
        for (String fileName : DEFAULT_CONFIG_FILES) {
            URL resource = getClass().getClassLoader().getResource(fileName);
            if (resource != null) {
                return fileName;
            }
        }
        throw new ConfigurationBindingException(
                "Could not find a default config file. Searched for: " +
                        String.join(", ", DEFAULT_CONFIG_FILES),
                null
        );
    }
}