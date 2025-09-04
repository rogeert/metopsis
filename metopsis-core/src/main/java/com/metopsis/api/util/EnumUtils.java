package com.metopsis.api.util;

import java.util.*;
import java.util.function.Predicate;
import java.util.function.Supplier;

public class EnumUtils {

    private EnumUtils() {
        // Prevent instantiation
    }


    public static boolean anyMatch(Enum<?> targetValue, Enum<?>... enums) {
        return Arrays.stream(enums)
                .anyMatch(it -> Objects.equals(it.name(), targetValue.name()));
    }

    public static <T, E extends Enum<E>> E fromValue(T targetValue, Class<E> clazz) {
        return fromValue(targetValue, clazz, null);
    }


    public static <T, E extends Enum<E>> E fromValue(T targetValue, Class<E> clazz, E defaultEnum) {
        final Predicate<E> defaultPredicate = getDefaultPredicate(targetValue);
        return fromValue(clazz, Collections.singletonList(defaultPredicate), defaultEnum);
    }


    public static <E extends Enum<E>> E fromValue(
            Class<E> clazz,
            Predicate<E> filterPredicate,
            E defaultEnum
    ) {
        return fromValue(clazz, Collections.singletonList(filterPredicate), defaultEnum);
    }


    public static <E extends Enum<E>> E fromValue(
            Class<E> clazz,
            Collection<Predicate<E>> filterPredicates,
            E defaultEnum
    ) {
        Objects.requireNonNull(clazz);
        Objects.requireNonNull(filterPredicates);

        return getOptionalValue(clazz, filterPredicates)
                .orElse(defaultEnum);
    }


    public static <T, E extends Enum<E>> E fromValueThrows(T targetValue, Class<E> clazz) throws Throwable {
        final Predicate<E> defaultPredicate = getDefaultPredicate(targetValue);
        final Supplier<? extends Throwable> defaultEnumSupplier = getDefaultEnumSupplier(targetValue);
        return fromValueThrows(clazz, Collections.singletonList(defaultPredicate), defaultEnumSupplier);
    }


    public static <T, E extends Enum<E>> E fromValueThrows(T targetValue, Class<E> clazz, Supplier<? extends Throwable> defaultEnumSupplier) throws Throwable {
        final Predicate<E> defaultPredicate = getDefaultPredicate(targetValue);
        return fromValueThrows(clazz, Collections.singletonList(defaultPredicate), defaultEnumSupplier);
    }


    public static <E extends Enum<E>> E fromValueThrows(
            Class<E> clazz,
            Predicate<E> filterPredicate,
            Supplier<? extends Throwable> defaultEnumSupplier
    ) throws Throwable {
        return fromValueThrows(clazz, Collections.singletonList(filterPredicate), defaultEnumSupplier);
    }



    public static <E extends Enum<E>> E fromValueThrows(
            Class<E> clazz,
            Collection<Predicate<E>> filterPredicates,
            Supplier<? extends Throwable> defaultEnumSupplier
    ) throws Throwable {
        return getOptionalValue(clazz, filterPredicates)
                .orElseThrow(defaultEnumSupplier);
    }


    private static <E extends Enum<E>> Optional<E> getOptionalValue(
            Class<E> clazz,
            Collection<Predicate<E>> filterPredicates
    ) {
        Objects.requireNonNull(clazz);
        Objects.requireNonNull(filterPredicates);

        final Predicate<E> fullPredicate = filterPredicates.stream()
                .reduce(x -> true, Predicate::and);

        return Arrays.stream(clazz.getEnumConstants())
                .filter(fullPredicate)
                .findAny();
    }


    private static <T, E extends Enum<E>> Predicate<E> getDefaultPredicate(T targetValue) {
        return it -> Objects.equals(it.name(), targetValue);
    }


    private static <T> Supplier<? extends Throwable> getDefaultEnumSupplier(T targetValue) {
        return () -> new IllegalArgumentException("Unknown enum value: " + targetValue);
    }

}