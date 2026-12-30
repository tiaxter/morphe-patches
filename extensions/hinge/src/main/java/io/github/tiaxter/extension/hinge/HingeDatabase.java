package io.github.tiaxter.extension.hinge;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.function.Consumer;

/**
 * Reads the likes, the matches and the dates of the messages from the database of Hinge, which only has those of now.
 * Its tables and columns are not obfuscated. Never writes to it. Not for the main thread.
 */
final class HingeDatabase implements AutoCloseable {

    // The kinds of LikedContent
    private static final int PHOTO = 1;
    private static final int PROMPT = 2;
    private static final int VIDEO = 3;
    private static final int VOICE = 4;
    private static final int VIDEO_PROMPT = 5;
    private static final int POLL = 6;
    private static final int DATE_IDEA = 7;
    private static final int ENDORSEMENT = 8;
    private static final int EPHEMERAL = 9;

    // What a person liked first, if they liked more than one thing
    private static final String FIRST_LIKED = " LEFT JOIN liked_content c ON c.id = "
            + "(SELECT id FROM liked_content WHERE userId = p.subjectId ORDER BY position LIMIT 1)";

    /** Someone who liked the user, or a match. */
    static final class Person {
        final String id;
        /** When they liked the user, in milliseconds, or null if the user liked them first. */
        final Long liked;
        /** When it became a match, or null. */
        final Long matched;
        /** What they liked, or null if it is not known. */
        final Stats.Item item;

        Person(String id, Long liked, Long matched, Stats.Item item) {
            this.id = id;
            this.liked = liked;
            this.matched = matched;
            this.item = item;
        }
    }

    /** The messages with a match that are on the device. */
    static final class Chat {
        final String id;
        final int messages;
        /** When the user wrote for the first and for the last time. */
        final long firstWritten;
        final long lastWritten;
        /** When the other person wrote for the last time, or 0. */
        final long lastReceived;

        Chat(String id, int messages, long firstWritten, long lastWritten, long lastReceived) {
            this.id = id;
            this.messages = messages;
            this.firstWritten = firstWritten;
            this.lastWritten = lastWritten;
            this.lastReceived = lastReceived;
        }
    }

    private final SQLiteDatabase db;

    HingeDatabase(File file) {
        // The default error handler deletes a database that it cannot read
        db = SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READONLY, broken -> {
        });
    }

    void readLikes(Consumer<Person> consumer) {
        try (Cursor cursor = db.rawQuery("SELECT p.subjectId, p.initiatedMatch, c.type, c.content FROM impressions p"
                + FIRST_LIKED, null)) {
            while (cursor.moveToNext()) {
                consumer.accept(new Person(cursor.getString(0), cursor.getLong(1), null, item(cursor, 2)));
            }
        }
    }

    void readMatches(Consumer<Person> consumer) {
        try (Cursor cursor = db.rawQuery("SELECT p.subjectId, p.initiatedMatch, p.reciprocatedMatch, "
                + "p.playerInitiated, c.type, c.content FROM matches p" + FIRST_LIKED, null)) {
            while (cursor.moveToNext()) {
                // Otherwise what was liked is of the other person
                boolean likedByThem = cursor.getInt(3) == 0;
                consumer.accept(new Person(cursor.getString(0), likedByThem ? cursor.getLong(1) : null,
                        cursor.getLong(2), likedByThem ? item(cursor, 4) : null));
            }
        }
    }

    /** Only the chats that the user wrote in. */
    void readChats(Consumer<Chat> consumer) {
        try (Cursor cursor = db.rawQuery("SELECT subjectId, COUNT(*), "
                + "MIN(CASE WHEN sentBySubject = 0 THEN sent END) AS first, "
                + "MAX(CASE WHEN sentBySubject = 0 THEN sent END), "
                + "MAX(CASE WHEN sentBySubject = 1 THEN sent END) "
                + "FROM chat_messages WHERE sent IS NOT NULL GROUP BY subjectId HAVING first IS NOT NULL", null)) {
            while (cursor.moveToNext()) {
                consumer.accept(new Chat(cursor.getString(0), cursor.getInt(1),
                        cursor.getLong(2), cursor.getLong(3), cursor.getLong(4)));
            }
        }
    }

    @Override
    public void close() {
        db.close();
    }

    private static Stats.Item item(Cursor cursor, int column) {
        if (cursor.isNull(column) || cursor.isNull(column + 1)) return null;
        return parse(cursor.getInt(column), cursor.getString(column + 1));
    }

    /** Null if an update of Hinge changed what it saves. */
    static Stats.Item parse(int type, String content) {
        JSONObject json;
        try {
            json = new JSONObject(content);
        } catch (JSONException e) {
            return null;
        }
        String title = "";
        String text = "";
        String photo = "";
        switch (type) {
            case PHOTO:
                title = text(json, "promptText");
                text = text(json, "caption");
                photo = text(json, "url");
                break;
            case VIDEO:
                title = text(json, "promptText");
                text = text(json, "caption");
                photo = text(json, "thumbnail");
                break;
            case PROMPT:
                title = text(json, "question");
                text = text(json, "answer");
                break;
            case VOICE:
                title = text(json, "question");
                break;
            case VIDEO_PROMPT:
                photo = text(json, "thumbnailUrl");
                break;
            case POLL:
                title = text(json, "questionText");
                break;
            case DATE_IDEA:
                break;
            case ENDORSEMENT:
                title = text(json, "promptText");
                text = text(json, "textContent");
                break;
            case EPHEMERAL:
                title = text(json, "promptText");
                text = text(json, "answerText");
                break;
            default:
                return null;
        }
        String id = text(json, "contentId");
        if (id.isEmpty()) id = text(json, "cdnId");
        if (id.isEmpty()) id = title + "\n" + text;
        return id.equals("\n") ? null : new Stats.Item(type + ":" + id, title, text, photo);
    }

    /** optString() gives the text "null" for a null. */
    private static String text(JSONObject json, String name) {
        return json.isNull(name) ? "" : json.optString(name).trim();
    }
}
