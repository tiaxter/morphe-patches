package io.github.tiaxter.extension.hinge;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The profiles that were shown, on the device only and never in a backup. Not for the main thread. */
final class HistoryStore extends SQLiteOpenHelper {

    private static final long ANY_VERSION = 0;

    static final class Entry {
        final String id;
        final String name;
        final List<String> photos;
        final boolean liked;
        /** When it was last shown, in milliseconds. */
        final long seen;

        Entry(String id, String name, List<String> photos, boolean liked, long seen) {
            this.id = id;
            this.name = name;
            this.photos = photos;
            this.liked = liked;
            this.seen = seen;
        }
    }

    HistoryStore(Context context) {
        super(context, new File(context.getNoBackupFilesDir(), "tiaxter_history.db").getPath(), null, 1);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        // Deleted profiles must not stay in the file
        db.rawQuery("PRAGMA secure_delete = ON", null).close();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE history (id TEXT PRIMARY KEY, name TEXT NOT NULL, photos TEXT NOT NULL, "
                + "seen INTEGER NOT NULL, liked INTEGER NOT NULL DEFAULT 0, app_version INTEGER NOT NULL, data BLOB)");
        db.execSQL("CREATE INDEX history_seen ON history (seen)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    /** Adds a profile, or updates it and moves it to the top. Whether it was liked is kept. {@code data} can be null. */
    void save(String id, String name, List<String> photos, long appVersion, ObjectCodec.Encoded data) {
        ContentValues values = new ContentValues();
        values.put("name", name);
        values.put("photos", String.join("\n", photos));
        values.put("seen", System.currentTimeMillis());
        values.put("app_version", data != null && data.portable ? ANY_VERSION : appVersion);
        values.put("data", data == null ? null : data.bytes);
        SQLiteDatabase db = getWritableDatabase();
        if (db.update("history", values, "id = ?", new String[]{id}) == 0) {
            values.put("id", id);
            db.insertOrThrow("history", null, values);
        }
    }

    void setLiked(String id) {
        ContentValues values = new ContentValues();
        values.put("liked", 1);
        getWritableDatabase().update("history", values, "id = ?", new String[]{id});
    }

    List<Entry> list() {
        List<Entry> entries = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT id, name, photos, liked, seen FROM history ORDER BY seen DESC", null)) {
            while (cursor.moveToNext()) {
                String photos = cursor.getString(2);
                entries.add(new Entry(
                        cursor.getString(0),
                        cursor.getString(1),
                        photos.isEmpty() ? new ArrayList<>() : Arrays.asList(photos.split("\n")),
                        cursor.getInt(3) != 0,
                        cursor.getLong(4)));
            }
        }
        return entries;
    }

    /** The full profile, or null if only another version of the app can read it. */
    byte[] getData(String id, long appVersion) {
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT data FROM history WHERE id = ? AND app_version IN (?, ?)",
                new String[]{id, String.valueOf(ANY_VERSION), String.valueOf(appVersion)})) {
            return cursor.moveToFirst() ? cursor.getBlob(0) : null;
        }
    }

    void clear() {
        getWritableDatabase().delete("history", null, null);
    }
}
