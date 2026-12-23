package com.metopsis.cli.protocol;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Turns records into bytes and back: component after component, without their names. Enums and the types of a sealed
 * interface are written by name, so adding one doesn't change the bytes of the others.
 *
 * <p>Everything read is checked, because it can come from another version or be damaged.
 */
public final class RecordCodec {

    private RecordCodec() {}

    /** Writes a value of this type. */
    public static void write(DataOutputStream out, Type type, Object value) throws IOException {
        Class<?> raw = rawClass(type);
        if (raw == String.class) {
            writeText(out, (String) value);
        } else if (raw == long.class || raw == Long.class) {
            out.writeLong((Long) value);
        } else if (raw == int.class) {
            out.writeInt((Integer) value);
        } else if (raw == Double.class) {
            out.writeDouble((Double) value);
        } else if (raw == boolean.class) {
            out.writeBoolean((Boolean) value);
        } else if (raw == Instant.class) {
            out.writeLong(((Instant) value).toEpochMilli());
        } else if (raw == Duration.class) {
            out.writeLong(((Duration) value).toNanos());
        } else if (raw == Optional.class) {
            Optional<?> optional = (Optional<?>) value;
            out.writeBoolean(optional.isPresent());
            if (optional.isPresent()) {
                write(out, elementType(type), optional.get());
            }
        } else if (raw == List.class) {
            List<?> list = (List<?>) value;
            out.writeInt(list.size());
            for (Object element : list) {
                write(out, elementType(type), element);
            }
        } else if (raw.isEnum()) {
            writeText(out, ((Enum<?>) value).name());
        } else if (raw.isSealed()) {
            writeText(out, value.getClass().getSimpleName());
            write(out, value.getClass(), value);
        } else if (raw.isRecord()) {
            for (RecordComponent component : raw.getRecordComponents()) {
                write(out, component.getGenericType(), valueOf(component, value));
            }
        } else {
            throw new IllegalArgumentException("No rule for writing " + type + ". Add one here.");
        }
    }

    /** Reads a value of this type. */
    public static Object read(DataInputStream in, Type type) throws IOException {
        Class<?> raw = rawClass(type);
        if (raw == String.class) {
            return readText(in);
        } else if (raw == long.class || raw == Long.class) {
            return in.readLong();
        } else if (raw == int.class) {
            return in.readInt();
        } else if (raw == Double.class) {
            return in.readDouble();
        } else if (raw == boolean.class) {
            return in.readBoolean();
        } else if (raw == Instant.class) {
            return Instant.ofEpochMilli(in.readLong());
        } else if (raw == Duration.class) {
            return Duration.ofNanos(in.readLong());
        } else if (raw == Optional.class) {
            return in.readBoolean() ? Optional.of(read(in, elementType(type))) : Optional.empty();
        } else if (raw == List.class) {
            int size = readSize(in);
            List<Object> list = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                list.add(read(in, elementType(type)));
            }
            return List.copyOf(list);
        } else if (raw.isEnum()) {
            String name = readText(in);
            return Arrays.stream(raw.getEnumConstants())
                    .filter(constant -> ((Enum<?>) constant).name().equals(name))
                    .findFirst()
                    .orElseThrow(() -> new DamagedMessageException("an unknown " + raw.getSimpleName()));
        } else if (raw.isSealed()) {
            String name = readText(in);
            Class<?> chosen = Arrays.stream(raw.getPermittedSubclasses())
                    .filter(permitted -> permitted.getSimpleName().equals(name))
                    .findFirst()
                    .orElseThrow(() -> new DamagedMessageException("an unknown " + raw.getSimpleName()));
            return read(in, chosen);
        } else if (raw.isRecord()) {
            return readRecord(in, raw);
        }
        throw new IllegalArgumentException("No rule for reading " + type + ". Add one here.");
    }

    private static Object readRecord(DataInputStream in, Class<?> type) throws IOException {
        RecordComponent[] components = type.getRecordComponents();
        Object[] values = new Object[components.length];
        for (int i = 0; i < components.length; i++) {
            values[i] = read(in, components[i].getGenericType());
        }
        Class<?>[] types = Arrays.stream(components).map(RecordComponent::getType).toArray(Class<?>[]::new);
        try {
            return type.getDeclaredConstructor(types).newInstance(values);
        } catch (InvocationTargetException e) {
            throw new DamagedMessageException("a " + type.getSimpleName() + " that isn't allowed", e);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Every record in a message must be public: " + type, e);
        }
    }

    private static Object valueOf(RecordComponent component, Object owner) {
        try {
            return Objects.requireNonNull(component.getAccessor().invoke(owner), component.getName());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Every record in a message must be public: " + owner.getClass(), e);
        }
    }

    private static void writeText(DataOutputStream out, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String readText(DataInputStream in) throws IOException {
        return new String(in.readNBytes(readSize(in)), StandardCharsets.UTF_8);
    }

    /** Never larger than what is left of the message, so that a damaged size can't fill the memory. */
    private static int readSize(DataInputStream in) throws IOException {
        int size = in.readInt();
        if (size < 0 || size > in.available()) {
            throw new DamagedMessageException("a size that can't be right");
        }
        return size;
    }

    private static Class<?> rawClass(Type type) {
        return type instanceof ParameterizedType parameterized
                ? (Class<?>) parameterized.getRawType()
                : (Class<?>) type;
    }

    private static Type elementType(Type type) {
        return ((ParameterizedType) type).getActualTypeArguments()[0];
    }
}
