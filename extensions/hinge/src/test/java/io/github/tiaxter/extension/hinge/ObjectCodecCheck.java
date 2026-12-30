package io.github.tiaxter.extension.hinge;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Checks that profiles survive {@link ObjectCodec}. It has no dependencies, run from extensions/hinge:
 * javac -d build/check src/main/java/io/github/tiaxter/extension/hinge/ObjectCodec.java \
 *     src/test/java/io/github/tiaxter/extension/hinge/ObjectCodecCheck.java
 * java -cp build/check io.github.tiaxter.extension.hinge.ObjectCodecCheck
 */
public final class ObjectCodecCheck {

    enum Kind { FIRST, SECOND { } }

    static class Base {
        final float x;

        Base(float x) {
            this.x = x;
        }
    }

    static final class Media extends Base {
        final String a;
        final Integer b;
        final Instant c;
        final Kind d;
        final Object e;

        Media(float x, String a, Integer b, Instant c, Kind d, Object e) {
            super(x);
            this.a = a;
            this.b = b;
            this.c = c;
            this.d = d;
            this.e = e;
        }
    }

    static final class None {
        static final None INSTANCE = new None();
    }

    static final class Service {
        final Thread thread = new Thread();
    }

    /** Media in another version of the app: other names, same fields. */
    static final class RenamedMedia extends Base {
        final String a;
        final Integer b;
        final Instant c;
        final RenamedKind d;
        final Object e;

        RenamedMedia() {
            super(0);
            a = null;
            b = null;
            c = null;
            d = null;
            e = null;
        }
    }

    enum RenamedKind { FIRST, SECOND }

    static final class ChangedMedia {
        final String a = null;
    }

    private static ObjectCodec codec(Class<?> media) {
        Map<String, Class<?>> models = new HashMap<>();
        models.put("Media", media);
        models.put("None", None.class);
        models.put("Kind", media == Media.class ? Kind.class : RenamedKind.class);
        return new ObjectCodec(models, ObjectCodecCheck.class.getClassLoader());
    }

    public static void main(String[] args) throws Exception {
        Instant now = Instant.ofEpochSecond(1_700_000_000L, 5);
        Media media = new Media(1.5f, "https://example.com/è.jpg", 3, now, Kind.SECOND, None.INSTANCE);
        Service service = new Service();
        Service otherService = new Service();
        Callable<String> lambda = () -> "";
        Object[] values = {Arrays.asList(media, null, Kind.SECOND), true, null, service, Collections.emptyList(), 7L, lambda};
        Class<?>[] types = {
                List.class, boolean.class, String.class, Service.class, List.class, long.class, Callable.class
        };
        boolean[] shared = {false, false, false, true, false, false, true};
        Object[] fallback = {null, null, null, otherService, null, null, "fallback"};

        ObjectCodec.Encoded encoded = codec(Media.class).encode(values, types, shared);
        Object[] decoded = codec(Media.class).decode(encoded.bytes, types, fallback);
        List<?> list = (List<?>) decoded[0];
        Media copy = (Media) list.get(0);
        check(encoded.portable);
        check(copy != media && copy.x == 1.5f && copy.a.equals(media.a) && copy.b == 3);
        check(copy.c.equals(now) && copy.d == Kind.SECOND && copy.e == None.INSTANCE);
        check(list.size() == 3 && list.get(1) == null && list.get(2) == Kind.SECOND);
        check(decoded[1].equals(true) && decoded[2] == null && decoded[5].equals(7L));
        check(decoded[3] == otherService);
        check(((List<?>) decoded[4]).isEmpty());
        check(decoded[6].equals("fallback"));

        // After an update that only changed the names
        decoded = codec(RenamedMedia.class).decode(encoded.bytes, types, fallback);
        RenamedMedia renamed = (RenamedMedia) ((List<?>) decoded[0]).get(0);
        check(renamed.x == 1.5f && renamed.a.equals(media.a) && renamed.b == 3 && renamed.c.equals(now));
        check(renamed.d == RenamedKind.SECOND && renamed.e == None.INSTANCE);
        check(((List<?>) decoded[0]).get(2) == RenamedKind.SECOND);

        // After an update that changed the fields, or the values
        checkFails(() -> codec(ChangedMedia.class).decode(encoded.bytes, types, fallback));
        checkFails(() -> codec(Media.class).decode(encoded.bytes, new Class<?>[]{List.class}, new Object[1]));

        // A class with no known name can only be read by the same version
        ObjectCodec unnamed = new ObjectCodec(new HashMap<>(), ObjectCodecCheck.class.getClassLoader());
        ObjectCodec.Encoded bound = unnamed.encode(values, types, shared);
        check(!bound.portable);
        check(((List<?>) unnamed.decode(bound.bytes, types, fallback)[0]).get(0) instanceof Media);

        // Data of a person is never replaced by that of another
        checkFails(() -> codec(Media.class).encode(values, types, new boolean[values.length]));

        // The order of the names that R8 gives
        check(ObjectCodec.fieldNames(Order.class).equals(Arrays.asList("a", "b", "A", "B", "aa")));
        System.out.println("OK");
    }

    static final class Order {
        int B;
        int aa;
        int b;
        int A;
        int a;
    }

    private static void checkFails(Callable<?> action) throws Exception {
        try {
            action.call();
        } catch (java.io.IOException expected) {
            return;
        }
        check(false);
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
