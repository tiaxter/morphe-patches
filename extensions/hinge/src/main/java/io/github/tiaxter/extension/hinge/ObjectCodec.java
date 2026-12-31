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
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Writes the model classes of the app to bytes and back. They are plain immutable classes, but obfuscated and with no
 * serializer, so they are read field by field.
 *
 * Obfuscated names change with every version of the app, so what is written does not depend on them: classes have the
 * name of the source code, and fields their position. The types of the fields are written too, and bytes of a class
 * that changed since are refused. Two fields of the same type that swapped their position would not be noticed.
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

    // R8 names the fields of a class in the order of the source code: a to z, A to Z, then two characters
    private static final Comparator<Field> SOURCE_ORDER = Comparator
            .comparingInt((Field field) -> field.getName().length())
            .thenComparing(field -> swapCase(field.getName()));

    /** {@code portable} is false if only this version of the app can read the bytes. */
    static final class Encoded {
        final byte[] bytes;
        final boolean portable;

        Encoded(byte[] bytes, boolean portable) {
            this.bytes = bytes;
            this.portable = portable;
        }
    }

    private final Map<String, Class<?>> models;
    private final ClassLoader loader;
    private boolean portable;

    /** {@code models} has the obfuscated classes by their name in the source code. Not for more than one thread. */
    ObjectCodec(Map<String, Class<?>> models, ClassLoader loader) {
        this.models = models;
        this.loader = loader;
    }

    /**
     * The values marked as shared are the same for every profile and are not written: {@link #decode} takes them from
     * its fallback. Any other value that cannot be written is an error, since the fallback has data of someone else.
     */
    Encoded encode(Object[] values, Class<?>[] types, boolean[] shared) throws IOException {
        portable = true;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        writeString(out, describe(types));
        for (int i = 0; i < values.length; i++) {
            if (shared[i]) out.writeByte(FALLBACK);
            else write(out, values[i], types[i], 0);
        }
        return new Encoded(bytes.toByteArray(), portable);
    }

    Object[] decode(byte[] bytes, Class<?>[] types, Object[] fallback)
            throws IOException, ReflectiveOperationException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        if (!readString(in).equals(describe(types))) throw new IOException("The values have other types");
        Object[] values = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            int tag = in.readByte();
            values[i] = tag == FALLBACK ? fallback[i] : read(in, tag, types[i]);
        }
        return values;
    }

    /** {@code type} is the declared type of the value. */
    private void write(DataOutputStream out, Object value, Class<?> type, int depth) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("Too deep");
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
            for (Object item : items) write(out, item, Object.class, depth + 1);
        } else if (value instanceof Enum) {
            out.writeByte(ENUM);
            Class<?> declaring = ((Enum<?>) value).getDeclaringClass();
            writeString(out, declaring == type ? "" : name(declaring));
            writeString(out, ((Enum<?>) value).name());
        } else {
            writeObject(out, value, depth);
        }
    }

    private void writeObject(DataOutputStream out, Object value, int depth) throws IOException {
        Class<?> type = value.getClass();
        // Also leaves out lambdas, whose interfaces are those of Kotlin
        if (isPlatform(type)) throw new IOException(type.getName());
        for (Class<?> implemented : type.getInterfaces()) {
            if (implemented.getName().startsWith("kotlin.")) throw new IOException(type.getName());
        }
        try {
            List<Field> fields = instanceFields(type);
            if (fields.isEmpty()) {
                if (singleton(type) != value) throw new IOException(type.getName());
                out.writeByte(SINGLETON);
                writeString(out, name(type));
                return;
            }
            out.writeByte(OBJECT);
            writeString(out, name(type));
            writeString(out, describe(types(fields)));
            for (Field field : fields) write(out, field.get(value), field.getType(), depth + 1);
        } catch (ReflectiveOperationException e) {
            throw new IOException(e);
        }
    }

    private Object read(DataInputStream in, int tag, Class<?> declaredType)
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
                for (int i = 0; i < size; i++) items.add(read(in, in.readByte(), Object.class));
                return items;
            }
            case ENUM: {
                String typeName = readString(in);
                Class<?> type = typeName.isEmpty() ? declaredType : modelClass(typeName);
                String name = readString(in);
                for (Object constant : type.getEnumConstants()) {
                    if (((Enum<?>) constant).name().equals(name)) return constant;
                }
                throw new IOException(type.getName() + " has no " + name);
            }
            case SINGLETON:
                return singleton(modelClass(readString(in)));
            case OBJECT: {
                Class<?> type = modelClass(readString(in));
                List<Field> fields = instanceFields(type);
                if (!readString(in).equals(describe(types(fields)))) {
                    throw new IOException(type.getName() + " has other fields");
                }
                Object value = allocate(type);
                for (Field field : fields) field.set(value, read(in, in.readByte(), field.getType()));
                return value;
            }
            default:
                throw new IOException("Unknown tag " + tag);
        }
    }

    /** A name for the class that the next versions of the app have too, if there is one. */
    private String name(Class<?> type) {
        String name = stableName(type);
        if (name != null) return name;
        portable = false;
        return type.getName();
    }

    private String stableName(Class<?> type) {
        for (Map.Entry<String, Class<?>> model : models.entrySet()) {
            if (model.getValue() == type) return model.getKey();
        }
        // Hinge keeps the names of the classes that it reads from JSON
        return type.getName().startsWith("co.hinge.") ? type.getName() : null;
    }

    private Class<?> modelClass(String name) throws ClassNotFoundException {
        Class<?> model = models.get(name);
        if (model != null) return model;
        Class<?> type = Class.forName(name, false, loader);
        // Never written, and the bytes can be of a file that the user chose
        if (isPlatform(type)) throw new ClassNotFoundException(name);
        return type;
    }

    private String describe(Class<?>[] types) {
        StringBuilder description = new StringBuilder();
        for (Class<?> type : types) {
            if (type.isPrimitive() || type.getName().startsWith("java.")) {
                description.append(type.getName());
            } else if (type.isEnum()) {
                for (Object constant : type.getEnumConstants()) {
                    description.append(((Enum<?>) constant).name()).append('|');
                }
            } else {
                String name = stableName(type);
                description.append(name == null ? "?" : name);
            }
            description.append(',');
        }
        return description.toString();
    }

    /** For the check. */
    static List<String> fieldNames(Class<?> type) {
        List<String> names = new ArrayList<>();
        for (Field field : instanceFields(type)) names.add(field.getName());
        return names;
    }

    private static Class<?>[] types(List<Field> fields) {
        Class<?>[] types = new Class<?>[fields.size()];
        for (int i = 0; i < types.length; i++) types[i] = fields.get(i).getType();
        return types;
    }

    private static String swapCase(String name) {
        StringBuilder swapped = new StringBuilder();
        for (char c : name.toCharArray()) {
            swapped.append(Character.isUpperCase(c) ? Character.toLowerCase(c) : Character.toUpperCase(c));
        }
        return swapped.toString();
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
            Arrays.sort(declared, SOURCE_ORDER);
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
