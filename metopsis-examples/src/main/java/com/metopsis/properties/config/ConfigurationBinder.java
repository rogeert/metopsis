package com.metopsis.properties.config;


import com.metopsis.properties.config.annotation.ConfigurationProperties;
import com.metopsis.properties.config.annotation.PropertyValue;
import com.metopsis.properties.config.converter.ConversionService;
import com.metopsis.properties.config.exception.ConfigurationBindingException;
import com.metopsis.properties.config.source.ConfigSourceLoader;
import com.metopsis.properties.config.util.StringUtils;

import java.lang.reflect.Field;
import java.util.Map;

public class ConfigurationBinder {
    private final ConversionService conversionService;
    private final Map<String, String> configuration;

    public ConfigurationBinder() {
        ConversionService cs = new ConversionService();
        cs.registerDefaultConverters();
        this.conversionService = cs;
        // Load configuration once and cache it.
        ConfigSourceLoader sourceLoader = new ConfigSourceLoader();
        String resourcePath = sourceLoader.findDefaultConfigFile();
        this.configuration = sourceLoader.loadFrom(resourcePath);
    }

    public void bind(Object instance) {
        Class<?> clazz = instance.getClass();
        try {
            String prefix = getPrefix(clazz);
            for (Field field : clazz.getDeclaredFields()) {

                final boolean isStatic = java.lang.reflect.Modifier.isStatic(field.getModifiers());

                if (isStatic) {
                    continue; // Skip static fields
                }

                final boolean isAccessible = field.isAccessible();

                String propertyKey = getPropertyKey(field, prefix);
                if (propertyKey != null && configuration.containsKey(propertyKey)) {
                    String value = configuration.get(propertyKey);
                    Object convertedValue = conversionService.convert(
                            value,
                            field.getType()
                    );

                    field.setAccessible(true);
                    field.set(instance, convertedValue);
                    field.setAccessible(isAccessible);
                }
            }
        } catch (Exception e) {
            throw new ConfigurationBindingException(
                    "Failed to bind properties to instance of " + clazz.getName(),
                    e
            );
        }
    }

    private String getPrefix(Class<?> clazz) {
        if (clazz.isAnnotationPresent(ConfigurationProperties.class)) {
            return clazz.getAnnotation(ConfigurationProperties.class).prefix();
        }
        return null;
    }

    private String getPropertyKey(Field field, String prefix) {
        if (field.isAnnotationPresent(PropertyValue.class)) {
            return field.getAnnotation(PropertyValue.class).value();
        }
        if (prefix != null) {
            String kebabCaseName = StringUtils.convertCamelCaseToKebabCase(
                    field.getName()
            );
            return prefix + "." + kebabCaseName;
        }
        return null;
    }
}