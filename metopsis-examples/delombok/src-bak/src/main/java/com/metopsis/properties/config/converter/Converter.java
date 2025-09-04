package com.metopsis.properties.config.converter;

@FunctionalInterface
public interface Converter<T> {
    T convert(String value);
}