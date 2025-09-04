package com.metopsis.properties.config.converter;

import com.metopsis.properties.config.exception.TypeConversionException;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Period;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;

@NoArgsConstructor
public class ConversionService {
    private final ConverterRegistry registry = new ConverterRegistry();

    private static final Pattern COMMA_SPLIT = Pattern.compile("\\s*,\\s*");

    public ConversionService registerDefaultConverters() {
        // Primitives and wrappers
        registry.register(String.class, s -> s);
        registry.register(Integer.class, ConversionService::toInteger);
        registry.register(int.class, ConversionService::toIntPrimitive);
        registry.register(Long.class, ConversionService::toLong);
        registry.register(long.class, ConversionService::toLongPrimitive);
        registry.register(Double.class, ConversionService::toDouble);
        registry.register(double.class, ConversionService::toDoublePrimitive);
        registry.register(Float.class, ConversionService::toFloat);
        registry.register(float.class, ConversionService::toFloatPrimitive);
        registry.register(Short.class, ConversionService::toShort);
        registry.register(short.class, ConversionService::toShortPrimitive);
        registry.register(Byte.class, ConversionService::toByte);
        registry.register(byte.class, ConversionService::toBytePrimitive);
        registry.register(Boolean.class, ConversionService::toBoolean);
        registry.register(boolean.class, ConversionService::toBooleanPrimitive);
        registry.register(Character.class, ConversionService::toCharacter);
        registry.register(char.class, ConversionService::toCharPrimitive);

        // Common Java types
        registry.register(BigDecimal.class, BigDecimal::new);
        registry.register(BigInteger.class, BigInteger::new);
        registry.register(URI.class, URI::create);
        registry.register(URL.class, ConversionService::toURL);
        registry.register(Path.class, s -> Paths.get(s.trim()));
        registry.register(Duration.class, ConversionService::toDuration);
        registry.register(Period.class, ConversionService::toPeriod);

        return this;
    }

    public <T> void registerConverter(Class<T> targetType, Converter<T> converter) {
        registry.register(targetType, converter);
    }

    public Object convert(String value, Class<?> targetType) {
        try {
            if (value == null) {
                return null;
            }

            // Direct converter
            Converter<?> direct = registry.getConverter(targetType);
            if (direct != null) {
                return convertWith(direct, value, targetType);
            }

            // Enums
            if (targetType.isEnum()) {
                return toEnum(value, (Class<? extends Enum<?>>) targetType);
            }

            // Collections: List<T> / Set<T> as simple comma-separated list. We only support raw List/Set here.
            if (List.class.equals(targetType)) {
                return toList(value, Function.identity());
            }
            if (Set.class.equals(targetType)) {
                return new LinkedHashSet<>(toList(value, Function.identity()));
            }

            // Fallback to simple numbers/boolean if not covered
            // Keep previous behavior to avoid regressions
            if (targetType == String.class) return value;
            if (targetType == int.class || targetType == Integer.class) return Integer.parseInt(value.trim());
            if (targetType == long.class || targetType == Long.class) return Long.parseLong(value.trim());
            if (targetType == double.class || targetType == Double.class) return Double.parseDouble(value.trim());
            if (targetType == boolean.class || targetType == Boolean.class) return parseBooleanFlexible(value);

            throw new IllegalArgumentException("Unsupported type for property conversion: " + targetType.getName());
        } catch (Exception e) {
            throw new TypeConversionException("Failed to convert value '" + value + "' to type " + targetType.getSimpleName(), e);
        }
    }

    private static Object convertWith(Converter<?> converter, String value, Class<?> type) {
        return converter.convert(value);
    }

    // ----- Primitive and wrapper converters -----
    private static Integer toInteger(String s) { return Integer.valueOf(s.trim()); }
    private static int toIntPrimitive(String s) { return Integer.parseInt(s.trim()); }
    private static Long toLong(String s) { return Long.valueOf(s.trim()); }
    private static long toLongPrimitive(String s) { return Long.parseLong(s.trim()); }
    private static Double toDouble(String s) { return Double.valueOf(s.trim()); }
    private static double toDoublePrimitive(String s) { return Double.parseDouble(s.trim()); }
    private static Float toFloat(String s) { return Float.valueOf(s.trim()); }
    private static float toFloatPrimitive(String s) { return Float.parseFloat(s.trim()); }
    private static Short toShort(String s) { return Short.valueOf(s.trim()); }
    private static short toShortPrimitive(String s) { return Short.parseShort(s.trim()); }
    private static Byte toByte(String s) { return Byte.valueOf(s.trim()); }
    private static byte toBytePrimitive(String s) { return Byte.parseByte(s.trim()); }
    private static Boolean toBoolean(String s) { return parseBooleanFlexible(s); }
    private static boolean toBooleanPrimitive(String s) { return parseBooleanFlexible(s); }
    private static Character toCharacter(String s) {
        String trimmed = s.trim();
        if (trimmed.length() != 1) {
            throw new IllegalArgumentException("Expected single character but got: '" + s + "'");
        }
        return trimmed.charAt(0);
    }
    private static char toCharPrimitive(String s) { return toCharacter(s); }

    // ----- Common Java type converters -----
    private static URL toURL(String s) {
        try {
            return new URL(s.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid URL: " + s, e);
        }
    }

    private static Duration toDuration(String s) {
        String v = s.trim();
        // Support ISO-8601 (e.g., PT15M) and simple shorthand like 15m, 10s, 2h
        if (v.isEmpty()) return Duration.ZERO;
        try {
            if (Character.toUpperCase(v.charAt(0)) == 'P') { // ISO-8601
                return Duration.parse(v);
            }
            return parseSimpleDuration(v);
        } catch (Exception ex) {
            // fallback to ISO again to surface proper error if needed
            return Duration.parse(v);
        }
    }

    private static Period toPeriod(String s) {
        String v = s.trim();
        // Support ISO-8601 (e.g., P1Y2M3D) and simple shorthand like 10d, 3m, 2y
        if (v.isEmpty()) return Period.ZERO;
        try {
            if (Character.toUpperCase(v.charAt(0)) == 'P') { // ISO-8601
                return Period.parse(v);
            }
            return parseSimplePeriod(v);
        } catch (Exception ex) {
            return Period.parse(v);
        }
    }

    // ----- Collections helpers -----
    private static <T> List<T> toList(String s, Function<String, T> elementMapper) {
        String trimmed = s.trim();
        if (trimmed.isEmpty()) return Collections.emptyList();
        String[] parts = COMMA_SPLIT.split(trimmed);
        List<T> result = new ArrayList<>(parts.length);
        for (String p : parts) {
            result.add(elementMapper.apply(p));
        }
        return result;
    }

    // ----- Enum support -----
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Object toEnum(String s, Class<? extends Enum<?>> enumType) {
        String normalized = s.trim();
        // Try exact name first
        try {
            return Enum.valueOf((Class) enumType, normalized);
        } catch (IllegalArgumentException ignored) {}
        // Try uppercase with underscores from kebab-case or space separated
        String upper = normalized.replace('-', '_').replace(' ', '_').toUpperCase(Locale.ROOT);
        return Enum.valueOf((Class) enumType, upper);
    }

    // ----- Boolean helper -----
    private static boolean parseBooleanFlexible(String s) {
        String v = s.trim().toLowerCase(Locale.ROOT);
        return switch (v) {
            case "true", "t", "yes", "y", "1", "on" -> true;
            case "false", "f", "no", "n", "0", "off" -> false;
            default -> Boolean.parseBoolean(v); // fallback to standard
        };
    }

    // ----- Duration/Period helper parsers -----
    private static Duration parseSimpleDuration(String v) {
        // Examples: 15m, 10s, 2h, 100ms
        if (v.endsWith("ms")) return Duration.ofMillis(Long.parseLong(v.substring(0, v.length()-2)));
        char last = Character.toLowerCase(v.charAt(v.length()-1));
        long num = Long.parseLong(v.substring(0, v.length()-1));
        return switch (last) {
            case 's' -> Duration.ofSeconds(num);
            case 'm' -> Duration.ofMinutes(num);
            case 'h' -> Duration.ofHours(num);
            case 'd' -> Duration.ofDays(num);
            default -> throw new IllegalArgumentException("Unsupported duration unit in: " + v);
        };
    }

    private static Period parseSimplePeriod(String v) {
        // Examples: 10d, 3m, 2y
        char last = Character.toLowerCase(v.charAt(v.length()-1));
        int num = Integer.parseInt(v.substring(0, v.length()-1));
        return switch (last) {
            case 'd' -> Period.ofDays(num);
            case 'm' -> Period.ofMonths(num);
            case 'y' -> Period.ofYears(num);
            default -> throw new IllegalArgumentException("Unsupported period unit in: " + v);
        };
    }
}