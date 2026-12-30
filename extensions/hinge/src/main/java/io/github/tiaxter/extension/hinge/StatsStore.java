package io.github.tiaxter.extension.hinge;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.io.File;

/**
 * Who liked the user, matched and replied, without names or messages. On the device only and never in a backup.
 * It keeps the people that Hinge has deleted. Not for the main thread.
 */
final class StatsStore extends SQLiteOpenHelper {

    private final File hinge;

    StatsStore(Context context) {
        super(context, new File(context.getNoBackupFilesDir(), "tiaxter_stats.db").getPath(), null, 1);
        hinge = context.getDatabasePath("db");
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        // What is deleted must not stay in the file
        db.rawQuery("PRAGMA secure_delete = ON", null).close();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        // replied and known are only about the chats that the user wrote in
        db.execSQL("CREATE TABLE people (id TEXT PRIMARY KEY, liked INTEGER, matched INTEGER, item TEXT, "
                + "wrote INTEGER NOT NULL DEFAULT 0, replied INTEGER NOT NULL DEFAULT 0, "
                + "known INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE items (id TEXT PRIMARY KEY, title TEXT NOT NULL, text TEXT NOT NULL, "
                + "photo TEXT NOT NULL)");
        db.execSQL("CREATE TABLE started (time INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    /** Copies what is new in the database of Hinge. */
    void collect() {
        if (!hinge.exists()) return;
        SQLiteDatabase db = getWritableDatabase();
        try (HingeDatabase source = new HingeDatabase(hinge)) {
            db.beginTransaction();
            try {
                db.execSQL("INSERT INTO started SELECT ? WHERE NOT EXISTS (SELECT 1 FROM started)",
                        new Object[]{System.currentTimeMillis()});
                long started = started(db);
                source.readLikes(person -> save(db, person));
                source.readMatches(person -> save(db, person));
                source.readChats(chat -> save(db, chat, started));
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
    }

    private static void save(SQLiteDatabase db, HingeDatabase.Person person) {
        Stats.Item item = person.item;
        // Hinge uses the time of now when the server gives none, so the first one that was seen is the best
        db.execSQL("INSERT INTO people (id, liked, matched, item) VALUES (?, ?, ?, ?) ON CONFLICT (id) DO UPDATE SET "
                        + "liked = MIN(COALESCE(liked, excluded.liked), COALESCE(excluded.liked, liked)), "
                        + "matched = COALESCE(matched, excluded.matched), item = COALESCE(item, excluded.item)",
                new Object[]{person.id, person.liked, person.matched, item == null ? null : item.key});
        if (item != null) {
            // The address of a photo can expire, so the last one is kept
            db.execSQL("INSERT OR REPLACE INTO items (id, title, text, photo) VALUES (?, ?, ?, ?)",
                    new Object[]{item.key, item.title, item.text, item.photo});
        }
    }

    private static void save(SQLiteDatabase db, HingeDatabase.Chat chat, long started) {
        boolean replied = chat.lastReceived > chat.firstWritten;
        // Until a chat is opened Hinge only has its last message, and there could be a reply before it
        boolean known = replied || chat.messages > 1 || chat.lastWritten >= started;
        db.execSQL("UPDATE people SET wrote = 1, replied = MAX(replied, ?), known = MAX(known, ?) WHERE id = ?",
                new Object[]{replied ? 1 : 0, known ? 1 : 0, chat.id});
    }

    Stats read() {
        SQLiteDatabase db = getReadableDatabase();
        Stats stats = new Stats(started(db), System.currentTimeMillis());
        try (Cursor cursor = db.rawQuery("SELECT p.liked, p.matched, p.wrote, p.replied, p.known, "
                + "i.id, i.title, i.text, i.photo FROM people p LEFT JOIN items i ON i.id = p.item", null)) {
            while (cursor.moveToNext()) {
                Stats.Item item = cursor.isNull(5) ? null : new Stats.Item(
                        cursor.getString(5), cursor.getString(6), cursor.getString(7), cursor.getString(8));
                stats.add(cursor.isNull(0) ? null : cursor.getLong(0), !cursor.isNull(1), item,
                        cursor.getInt(2) != 0, cursor.getInt(3) != 0, cursor.getInt(4) != 0);
            }
        }
        return stats;
    }

    /** When the statistics started, or now. */
    private static long started(SQLiteDatabase db) {
        try (Cursor cursor = db.rawQuery("SELECT time FROM started", null)) {
            return cursor.moveToFirst() ? cursor.getLong(0) : System.currentTimeMillis();
        }
    }

    void clear() {
        SQLiteDatabase db = getWritableDatabase();
        for (String table : new String[]{"people", "items", "started"}) db.delete(table, null, null);
    }
}
