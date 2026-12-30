package io.github.tiaxter.extension.hinge;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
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
        final String url;
        final Integer width;
        final Instant created;
        final Kind kind;
        final Object text;

        Media(float x, String url, Integer width, Instant created, Kind kind, Object text) {
            super(x);
            this.url = url;
            this.width = width;
            this.created = created;
            this.kind = kind;
            this.text = text;
        }
    }

    static final class None {
        static final None INSTANCE = new None();
    }

    static final class Service {
        final Thread thread = new Thread();
    }

    public static void main(String[] args) throws Exception {
        Instant now = Instant.ofEpochSecond(1_700_000_000L, 5);
        Media media = new Media(1.5f, "https://example.com/è.jpg", 3, now, Kind.SECOND, None.INSTANCE);
        Service service = new Service();
        Service otherService = new Service();
        Callable<String> lambda = () -> "";
        Object[] values = {Arrays.asList(media, null), true, null, service, Collections.emptyList(), 7L, lambda};
        boolean[] shared = {false, false, false, true, false, false, true};
        Object[] fallback = {null, null, null, otherService, null, null, "fallback"};

        Object[] decoded = ObjectCodec.decode(
                ObjectCodec.encode(values, shared), ObjectCodecCheck.class.getClassLoader(), fallback);

        List<?> list = (List<?>) decoded[0];
        Media copy = (Media) list.get(0);
        check(copy != media && copy.x == 1.5f && copy.url.equals(media.url) && copy.width == 3);
        check(copy.created.equals(now) && copy.kind == Kind.SECOND && copy.text == None.INSTANCE);
        check(list.size() == 2 && list.get(1) == null);
        check(decoded[1].equals(true) && decoded[2] == null && decoded[5].equals(7L));
        check(decoded[3] == otherService);
        check(((List<?>) decoded[4]).isEmpty());
        check(decoded[6].equals("fallback"));

        try {
            ObjectCodec.encode(values, new boolean[values.length]);
        } catch (java.io.IOException expected) {
            System.out.println("OK");
            return;
        }
        check(false);
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
