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

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Saves photos and videos in the gallery, as Hinge serves them. It needs no permission: an app can always add its own files. */
final class MediaSaver {

    interface Callback {
        void onResult(boolean saved);
    }

    private static final String FOLDER = Environment.DIRECTORY_PICTURES + "/Hinge";
    private static final long MAX_VIDEO_BYTES = 500_000_000;

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private MediaSaver() {
    }

    interface Content {
        void write(OutputStream out) throws IOException;
    }

    /** {@code number} is the position in the profile. The callback runs on the main thread. */
    static void save(Context context, String url, boolean video, String name, int number, Callback callback) {
        ContentResolver resolver = context.getApplicationContext().getContentResolver();
        EXECUTOR.execute(() -> {
            boolean saved = false;
            try {
                if (video) saveVideo(resolver, url, name, number);
                else savePhoto(resolver, PhotoLoader.download(url), name, number);
                saved = true;
            } catch (IOException | RuntimeException e) {
                // Not the message, which could have the address
                Log.w("HingeHistory", "Not saved: " + e.getClass().getName());
            }
            boolean result = saved;
            MAIN.post(() -> callback.onResult(result));
        });
    }

    private static void savePhoto(ContentResolver resolver, byte[] photo, String name, int number)
            throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(photo, 0, photo.length, options);
        String extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(options.outMimeType);
        if (extension == null) throw new IOException("Not an image");
        write(resolver, MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                options.outMimeType, extension, name, number, out -> out.write(photo));
    }

    /** Straight to the file, because a video can be too large for the memory. */
    private static void saveVideo(ContentResolver resolver, String url, String name, int number) throws IOException {
        write(resolver, MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                "video/mp4", "mp4", name, number, out -> {
                    Mp4Check check = new Mp4Check(out);
                    PhotoLoader.copy(url, check, MAX_VIDEO_BYTES);
                    check.finish();
                });
    }

    /** Fails if what is written is not an MP4, for example the playlist of a stream. */
    static final class Mp4Check extends FilterOutputStream {
        // An MP4 has these letters after the four bytes of a size
        private static final String TYPE = "ftyp";
        private int position;

        Mp4Check(OutputStream out) {
            super(out);
        }

        @Override
        public void write(int value) throws IOException {
            write(new byte[]{(byte) value}, 0, 1);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            for (int i = 0; i < length && position < 8; i++, position++) {
                if (position >= 4 && bytes[offset + i] != TYPE.charAt(position - 4)) throw new IOException("Not an MP4");
            }
            out.write(bytes, offset, length);
        }

        void finish() throws IOException {
            if (position < 8) throw new IOException("Not an MP4");
        }
    }

    private static void write(
            ContentResolver resolver, Uri collection, String type, String extension, String name, int number,
            Content content) throws IOException {
        // With the time, because two people can have the same name
        String time = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
        publish(resolver, collection, FOLDER, fileName(name) + "_" + time + "_" + number + "." + extension, type, content);
    }

    /** The name of a person as part of the name of a file. */
    static String fileName(String name) {
        return name.replaceAll("[^\\p{L}\\p{M}\\p{N}]+", "_");
    }

    /** Creates a file that other apps can see. If it fails, it leaves nothing behind. */
    static Uri publish(
            ContentResolver resolver, Uri collection, String folder, String fileName, String type, Content content)
            throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, type);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, folder);
        // Hidden from other apps until it is complete
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = resolver.insert(collection, values);
        if (uri == null) throw new IOException("Not created");
        try {
            try (OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) throw new IOException("Not opened");
                content.write(out);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (resolver.update(uri, values, null, null) == 0) throw new IOException("Not published");
            return uri;
        } catch (IOException | RuntimeException e) {
            resolver.delete(uri, null, null);
            throw e;
        }
    }
}
