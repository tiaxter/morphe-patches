package io.github.tiaxter.extension.hinge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes the model classes of the app to bytes and back. They are plain immutable classes, but obfuscated and with no
 * serializer, so they are read field by field. Names change with every version of the app: bytes must only be read by
 * the version that wrote them.
 */
final class ObjectCodec {

    private static final int NULL = 0;
    private static final int BOOLEAN = 1;
    private static final int INT = 2;
    private static final int LONG = 3;
    private static final int FLOAT = 4;
    private static final int DOUBLE = 5;
    private static final int STRING = 6;
    private static final int INSTANT = 7;
    private static final int LIST = 8;
    private static final int ENUM = 9;
    private static final int SINGLETON = 10;
    private static final int OBJECT = 11;
    private static final int FALLBACK = 12;

    // Profiles are shallow. Something deeper is not data, such as a service of the app.
    private static final int MAX_DEPTH = 12;

    private ObjectCodec() {
    }

    private static final class UnsupportedValueException extends IOException {
        UnsupportedValueException(String message) {
            super(message);
        }
    }

    /**
     * The values marked as shared are the same for every profile. If one is not plain data it is not written:
     * {@link #decode} takes it from its fallback instead. Any other value that cannot be written is an error, since
     * the fallback would show data of someone else.
     */
    static byte[] encode(Object[] values, boolean[] shared) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(values.length);
        for (int i = 0; i < values.length; i++) {
            ByteArrayOutputStream valueBytes = new ByteArrayOutputStream();
            try {
                write(new DataOutputStream(valueBytes), values[i], 0);
            } catch (UnsupportedValueException e) {
                if (!shared[i]) throw e;
                out.writeByte(FALLBACK);
                continue;
            }
            valueBytes.writeTo(out);
        }
        return bytes.toByteArray();
    }

    static Object[] decode(byte[] bytes, ClassLoader loader, Object[] fallback)
            throws IOException, ReflectiveOperationException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        int count = in.readInt();
        if (count != fallback.length) throw new IOException("Expected " + fallback.length + " values, not " + count);
        Object[] values = new Object[count];
        for (int i = 0; i < count; i++) {
            int tag = in.readByte();
            values[i] = tag == FALLBACK ? fallback[i] : read(in, tag, loader);
        }
        return values;
    }

    private static void write(DataOutputStream out, Object value, int depth) throws IOException {
        if (depth > MAX_DEPTH) throw new UnsupportedValueException("Too deep");
        if (value == null) {
            out.writeByte(NULL);
        } else if (value instanceof Boolean) {
            out.writeByte(BOOLEAN);
            out.writeBoolean((Boolean) value);
        } else if (value instanceof Integer) {
            out.writeByte(INT);
            out.writeInt((Integer) value);
        } else if (value instanceof Long) {
            out.writeByte(LONG);
            out.writeLong((Long) value);
        } else if (value instanceof Float) {
            out.writeByte(FLOAT);
            out.writeFloat((Float) value);
        } else if (value instanceof Double) {
            out.writeByte(DOUBLE);
            out.writeDouble((Double) value);
        } else if (value instanceof String) {
            out.writeByte(STRING);
            writeString(out, (String) value);
        } else if (value instanceof Instant) {
            out.writeByte(INSTANT);
            out.writeLong(((Instant) value).getEpochSecond());
            out.writeInt(((Instant) value).getNano());
        } else if (value instanceof List) {
            Object[] items = ((List<?>) value).toArray();
            out.writeByte(LIST);
            out.writeInt(items.length);
            for (Object item : items) write(out, item, depth + 1);
        } else if (value instanceof Enum) {
            out.writeByte(ENUM);
            writeString(out, ((Enum<?>) value).getDeclaringClass().getName());
            writeString(out, ((Enum<?>) value).name());
        } else {
            writeObject(out, value, depth);
        }
    }

    private static void writeObject(DataOutputStream out, Object value, int depth) throws IOException {
        Class<?> type = value.getClass();
        // Also leaves out lambdas, whose interfaces are those of Kotlin
        if (isPlatform(type)) throw new UnsupportedValueException(type.getName());
        for (Class<?> implemented : type.getInterfaces()) {
            if (implemented.getName().startsWith("kotlin.")) throw new UnsupportedValueException(type.getName());
        }
        try {
            List<Field> fields = instanceFields(type);
            if (fields.isEmpty()) {
                if (singleton(type) != value) throw new UnsupportedValueException(type.getName());
                out.writeByte(SINGLETON);
                writeString(out, type.getName());
                return;
            }
            out.writeByte(OBJECT);
            writeString(out, type.getName());
            out.writeInt(fields.size());
            for (Field field : fields) write(out, field.get(value), depth + 1);
        } catch (ReflectiveOperationException e) {
            throw new IOException(e);
        }
    }

    private static Object read(DataInputStream in, int tag, ClassLoader loader)
            throws IOException, ReflectiveOperationException {
        switch (tag) {
            case NULL:
                return null;
            case BOOLEAN:
                return in.readBoolean();
            case INT:
                return in.readInt();
            case LONG:
                return in.readLong();
            case FLOAT:
                return in.readFloat();
            case DOUBLE:
                return in.readDouble();
            case STRING:
                return readString(in);
            case INSTANT:
                return Instant.ofEpochSecond(in.readLong(), in.readInt());
            case LIST: {
                int size = in.readInt();
                List<Object> items = new ArrayList<>();
                for (int i = 0; i < size; i++) items.add(read(in, in.readByte(), loader));
                return items;
            }
            case ENUM: {
                Class<?> type = modelClass(readString(in), loader);
                String name = readString(in);
                for (Object constant : type.getEnumConstants()) {
                    if (((Enum<?>) constant).name().equals(name)) return constant;
                }
                throw new IOException(type.getName() + " has no " + name);
            }
            case SINGLETON:
                return singleton(modelClass(readString(in), loader));
            case OBJECT: {
                Class<?> type = modelClass(readString(in), loader);
                List<Field> fields = instanceFields(type);
                int count = in.readInt();
                if (count != fields.size()) throw new IOException(type.getName() + " has other fields");
                Object value = allocate(type);
                for (Field field : fields) field.set(value, read(in, in.readByte(), loader));
                return value;
            }
            default:
                throw new IOException("Unknown tag " + tag);
        }
    }

    private static Class<?> modelClass(String name, ClassLoader loader) throws ClassNotFoundException {
        return Class.forName(name, true, loader);
    }

    private static boolean isPlatform(Class<?> type) {
        String name = type.getName();
        return type.isArray() || type.getClassLoader() == null || type.getClassLoader() == Object.class.getClassLoader()
                || name.startsWith("java.") || name.startsWith("android.") || name.startsWith("androidx.")
                || name.startsWith("kotlin.") || name.startsWith("kotlinx.") || name.startsWith("okhttp3.");
    }

    /** The fields of the class and of those it extends, always in the same order. */
    private static List<Field> instanceFields(Class<?> type) {
        List<Field> fields = new ArrayList<>();
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            Field[] declared = current.getDeclaredFields();
            java.util.Arrays.sort(declared, (a, b) -> a.getName().compareTo(b.getName()));
            for (Field field : declared) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                fields.add(field);
            }
        }
        return fields;
    }

    /** The only instance of a Kotlin object, or null. */
    private static Object singleton(Class<?> type) throws IllegalAccessException {
        for (Field field : type.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == type) {
                field.setAccessible(true);
                return field.get(null);
            }
        }
        return null;
    }

    /** Creates an object without its constructor, whose parameters are not known. Gson does the same. */
    private static Object allocate(Class<?> type) throws ReflectiveOperationException {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field instance = unsafeClass.getDeclaredField("theUnsafe");
        instance.setAccessible(true);
        return unsafeClass.getMethod("allocateInstance", Class.class).invoke(instance.get(null), type);
    }

    // writeUTF is limited to 64 KB
    private static void writeString(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes("UTF-8");
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String readString(DataInputStream in) throws IOException {
        byte[] bytes = new byte[in.readInt()];
        in.readFully(bytes);
        return new String(bytes, "UTF-8");
    }
}
