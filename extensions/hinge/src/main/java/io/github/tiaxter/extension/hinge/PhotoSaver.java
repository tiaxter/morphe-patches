package io.github.tiaxter.extension.hinge;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.webkit.MimeTypeMap;

import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Saves photos in the gallery, as Hinge serves them. It needs no permission: an app can always add its own files. */
final class PhotoSaver {

    interface Callback {
        void onResult(boolean saved);
    }

    private static final String FOLDER = Environment.DIRECTORY_PICTURES + "/Hinge";

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private PhotoSaver() {
    }

    /** {@code number} is the position of the photo in the profile. The callback runs on the main thread. */
    static void save(Context context, String url, String name, int number, Callback callback) {
        ContentResolver resolver = context.getApplicationContext().getContentResolver();
        EXECUTOR.execute(() -> {
            boolean saved = false;
            try {
                write(resolver, PhotoLoader.download(url), name, number);
                saved = true;
            } catch (IOException | RuntimeException e) {
                // Not the message, which could have the address
                Log.w("HingeHistory", "Photo not saved: " + e.getClass().getName());
            }
            boolean result = saved;
            MAIN.post(() -> callback.onResult(result));
        });
    }

    private static void write(ContentResolver resolver, byte[] photo, String name, int number) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(photo, 0, photo.length, options);
        String extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(options.outMimeType);
        if (extension == null) throw new IOException("Not an image");

        // With the time, because two people can have the same name
        String time = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME,
                name.replaceAll("[^\\p{L}\\p{M}\\p{N}]+", "_") + "_" + time + "_" + number + "." + extension);
        values.put(MediaStore.Images.Media.MIME_TYPE, options.outMimeType);
        values.put(MediaStore.Images.Media.RELATIVE_PATH, FOLDER);
        // Hidden from the gallery until it is complete
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = resolver.insert(
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        if (uri == null) throw new IOException("Not created");
        try {
            try (OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) throw new IOException("Not opened");
                out.write(photo);
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            if (resolver.update(uri, values, null, null) == 0) throw new IOException("Not published");
        } catch (IOException | RuntimeException e) {
            resolver.delete(uri, null, null);
            throw e;
        }
    }
}
