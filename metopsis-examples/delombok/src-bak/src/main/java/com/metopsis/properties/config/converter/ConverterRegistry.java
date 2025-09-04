package com.metopsis.properties.config.converter;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ConverterRegistry {
    private final Map<Class<?>, Converter<?>> converters = new ConcurrentHashMap<>();

    public <T> void register(Class<T> targetType, Converter<T> converter) {
        converters.put(targetType, converter);
    }

    @SuppressWarnings("unchecked")
    public <T> Converter<T> getConverter(Class<T> targetType) {
        return (Converter<T>) converters.get(targetType);
    }

    public boolean hasConverter(Class<?> targetType) {
        return converters.containsKey(targetType);
    }
}