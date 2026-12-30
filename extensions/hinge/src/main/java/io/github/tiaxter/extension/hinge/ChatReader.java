package io.github.tiaxter.extension.hinge;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;

import java.io.Closeable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the chats that Hinge has on the device. Hinge is obfuscated but its database is not, and this opens it on its
 * own and only to read it.
 */
final class ChatReader implements Closeable {

    private static final String DATABASE = "db";

    private final SQLiteDatabase database;

    ChatReader(Context context) {
        // The default handler deletes a database that it takes as damaged, and this one is of Hinge
        database = SQLiteDatabase.openDatabase(context.getDatabasePath(DATABASE).getPath(), null,
                SQLiteDatabase.OPEN_READONLY, damaged -> {
                    throw new SQLiteException("Damaged");
                });
    }

    @Override
    public void close() {
        database.close();
    }

    /** The ids of the people with at least a message, the last chat first. */
    List<String> people() {
        List<String> people = new ArrayList<>();
        try (Cursor cursor = database.rawQuery(
                "SELECT subjectId FROM chat_messages GROUP BY subjectId ORDER BY MAX(IFNULL(sent, created)) DESC",
                null)) {
            while (cursor.moveToNext()) people.add(cursor.getString(0));
        }
        return people;
    }

    /** {@code unknown} is the name of a person without one. */
    ChatText.Chat read(String subjectId, String unknown) {
        String[] person = {subjectId};
        ChatText.Chat chat = new ChatText.Chat();
        String name = first("SELECT firstName FROM profiles WHERE userId = ?", person);
        chat.name = name == null || name.trim().isEmpty() ? unknown : name.trim();
        chat.likeComment = first("SELECT comment FROM liked_content WHERE userId = ? AND comment != ''", person);

        Map<String, String> transcripts = new HashMap<>();
        try (Cursor cursor = database.rawQuery(
                "SELECT messageId, transcript FROM chat_voice_note_audio_transcript WHERE transcript NOTNULL AND "
                        + "messageId IN (SELECT localId FROM chat_messages WHERE subjectId = ?)", person)) {
            while (cursor.moveToNext()) transcripts.put(cursor.getString(0), cursor.getString(1));
        }

        try (Cursor cursor = database.rawQuery(
                "SELECT localId, remoteId, IFNULL(sent, created), sentBySubject, sendStatus, body, voiceNoteData, "
                        + "quotedMessageId, unsupportedContent NOTNULL, subjectReactions, playerReactions "
                        + "FROM chat_messages WHERE subjectId = ? ORDER BY IFNULL(sent, created), created", person)) {
            while (cursor.moveToNext()) {
                ChatText.Message message = new ChatText.Message();
                message.localId = cursor.getString(0);
                message.remoteId = cursor.getString(1);
                message.time = cursor.getLong(2);
                message.fromMatch = cursor.getInt(3) != 0;
                message.status = cursor.getString(4);
                message.body = cursor.getString(5);
                message.voice = cursor.getString(6);
                message.transcript = transcripts.get(message.localId);
                message.quotedId = cursor.getString(7);
                message.unsupported = cursor.getInt(8) != 0;
                message.matchReactions = cursor.getString(9);
                message.ownReactions = cursor.getString(10);
                chat.messages.add(message);
            }
        }
        return chat;
    }

    private String first(String sql, String[] arguments) {
        try (Cursor cursor = database.rawQuery(sql, arguments)) {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        }
    }
}
