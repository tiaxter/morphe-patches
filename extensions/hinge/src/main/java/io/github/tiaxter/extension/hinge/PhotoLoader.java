package io.github.tiaxter.extension.hinge;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loads photos from their address. If one cannot be loaded, for example because its address expired, the view stays
 * empty and what is behind it shows.
 */
final class PhotoLoader {

    private static final int TIMEOUT = 15_000;
    private static final int FADE = 200;
    private static final int MAX_BYTES = 20_000_000;

    // ponytail: memory only, add a disk cache if scrolling a long history uses too much data
    private static final LruCache<String, Bitmap> CACHE =
            new LruCache<String, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 8)) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount();
                }
            };
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(4);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private PhotoLoader() {
    }

    static void clear() {
        CACHE.evictAll();
    }

    /** Main thread only. */
    static void load(ImageView view, String url, int width) {
        String key = width + " " + url;
        view.setTag(key);
        Bitmap cached = CACHE.get(key);
        view.animate().cancel();
        view.setAlpha(1f);
        view.setImageBitmap(cached);
        if (cached != null || url == null) return;
        EXECUTOR.execute(() -> {
            // The view was recycled for another photo
            if (view.getTag() != key) return;
            try {
                Bitmap bitmap = decode(download(url), width);
                CACHE.put(key, bitmap);
                MAIN.post(() -> {
                    if (view.getTag() != key) return;
                    view.setImageBitmap(bitmap);
                    view.setAlpha(0f);
                    view.animate().alpha(1).setDuration(FADE);
                });
            } catch (IOException e) {
                // Not the address, which identifies a person
                Log.w("HingeHistory", "Photo not loaded: " + e.getClass().getSimpleName());
            }
        });
    }

    /** Not for the main thread. */
    static byte[] download(String url) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy(url, out, MAX_BYTES);
        return out.toByteArray();
    }

    /** Not for the main thread. */
    static void copy(String url, OutputStream out, long maximum) throws IOException {
        if (!url.startsWith("https://")) throw new IOException("Not HTTPS");
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(TIMEOUT);
        connection.setReadTimeout(TIMEOUT);
        try (InputStream in = connection.getInputStream()) {
            long total = 0;
            byte[] buffer = new byte[16_384];
            for (int read; (read = in.read(buffer)) != -1; ) {
                total += read;
                if (total > maximum) throw new IOException("Too large");
                out.write(buffer, 0, read);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static Bitmap decode(byte[] bytes, int width) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        options.inSampleSize = Math.max(1, Integer.highestOneBit(Math.max(1, options.outWidth / width)));
        options.inJustDecodeBounds = false;
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (bitmap == null) throw new IOException("Not an image");
        return bitmap;
    }
}
