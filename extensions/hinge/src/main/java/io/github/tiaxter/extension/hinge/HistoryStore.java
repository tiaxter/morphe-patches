package io.github.tiaxter.extension.hinge;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The profiles that were shown, on the device only. {@link Backup} can copy them. Not for the main thread. */
final class HistoryStore extends SQLiteOpenHelper {

    private static final long ANY_VERSION = 0;

    static final class Entry {
        final String id;
        final String name;
        final List<String> photos;
        final boolean liked;
        /** When it was last shown, in milliseconds. */
        final long seen;
        /** What was written with the likes, the last one first. */
        final List<Message> messages;

        Entry(String id, String name, List<String> photos, boolean liked, long seen, List<Message> messages) {
            this.id = id;
            this.name = name;
            this.photos = photos;
            this.liked = liked;
            this.seen = seen;
            this.messages = messages;
        }
    }

    /** What was written with a like, and what the like was about. All but the text can be null. */
    static final class Message {
        final String text;
        final String photo;
        final String question;
        final String answer;

        Message(String text, String photo, String question, String answer) {
            this.text = text;
            this.photo = photo;
            this.question = question;
            this.answer = answer;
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

    /**
     * Added after the first release. It is not a new version of the database, because the older versions of the patch
     * could then no longer open it.
     */
    @Override
    public void onOpen(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS messages (id TEXT PRIMARY KEY, person TEXT NOT NULL, "
                + "sent INTEGER NOT NULL, text TEXT NOT NULL, photo TEXT, question TEXT, answer TEXT)");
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

    /** {@code id} is the one of the like: saving it again replaces it. */
    void saveMessage(String id, String person, Message message) {
        ContentValues values = new ContentValues();
        values.put("id", id);
        values.put("person", person);
        values.put("sent", System.currentTimeMillis());
        values.put("text", message.text);
        values.put("photo", message.photo);
        values.put("question", message.question);
        values.put("answer", message.answer);
        getWritableDatabase().insertWithOnConflict("messages", null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    private Map<String, List<Message>> messages() {
        Map<String, List<Message>> messages = new HashMap<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT person, text, photo, question, answer FROM messages ORDER BY sent DESC", null)) {
            while (cursor.moveToNext()) {
                messages.computeIfAbsent(cursor.getString(0), person -> new ArrayList<>()).add(new Message(
                        cursor.getString(1), cursor.getString(2), cursor.getString(3), cursor.getString(4)));
            }
        }
        return messages;
    }

    List<Entry> list() {
        Map<String, List<Message>> messages = messages();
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
                        cursor.getLong(4),
                        messages.getOrDefault(cursor.getString(0), new ArrayList<>())));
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

    boolean isEmpty() {
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT EXISTS (SELECT 1 FROM history) OR EXISTS (SELECT 1 FROM messages)", null)) {
            return !cursor.moveToFirst() || cursor.getInt(0) == 0;
        }
    }

    void export(BackupFile.Writer out) throws IOException {
        for (String table : new String[]{"history", "messages"}) {
            out.table(table, getReadableDatabase().rawQuery("SELECT * FROM " + table, null));
        }
    }

    void inTransaction(Runnable action) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            action.run();
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Adds a row of a backup. Of a profile that is already here, the last one that was seen is kept. */
    boolean restore(String table, BackupFile.Row row) {
        SQLiteDatabase db = getWritableDatabase();
        if (table.equals("history")) {
            String newer = "CASE WHEN excluded.seen > seen THEN excluded.";
            // One with the full profile is better than one without
            String better = "CASE WHEN excluded.data IS NOT NULL AND (data IS NULL OR excluded.seen > seen) "
                    + "THEN excluded.";
            db.execSQL("INSERT INTO history (id, name, photos, seen, liked, app_version, data) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO UPDATE SET "
                    + "name = " + newer + "name ELSE name END, photos = " + newer + "photos ELSE photos END, "
                    + "app_version = " + better + "app_version ELSE app_version END, "
                    + "data = " + better + "data ELSE data END, "
                    + "liked = MAX(liked, excluded.liked), seen = MAX(seen, excluded.seen)",
                    row.values("id", "name", "photos", "seen", "liked", "app_version", "data"));
            return true;
        }
        if (table.equals("messages")) {
            db.execSQL("INSERT INTO messages (id, person, sent, text, photo, question, answer) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO NOTHING",
                    row.values("id", "person", "sent", "text", "photo", "question", "answer"));
            return true;
        }
        return false;
    }

    void clear() {
        getWritableDatabase().delete("history", null, null);
        getWritableDatabase().delete("messages", null, null);
    }
}
