package com.metopsis.properties.config.util;

import lombok.experimental.UtilityClass;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

@UtilityClass
public class StringUtils {
    private static final Pattern KEBAB_CASE_PATTERN = Pattern.compile(
            "([a-z0-9])([A-Z])"
    );

    public static String convertCamelCaseToKebabCase(String input) {
        Matcher matcher = KEBAB_CASE_PATTERN.matcher(input);
        return matcher.replaceAll("$1-$2").toLowerCase();
    }
}