package io.github.tiaxter.extension.hinge;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;

/**
 * Checks the text of a chat. It has no dependencies, run from extensions/hinge:
 * javac -d build/check src/main/java/io/github/tiaxter/extension/hinge/ChatText.java \
 *     src/test/java/io/github/tiaxter/extension/hinge/ChatTextCheck.java
 * java -cp build/check io.github.tiaxter.extension.hinge.ChatTextCheck
 */
public final class ChatTextCheck {

    private static final Instant START = Instant.parse("2026-11-03T20:04:00Z");

    public static void main(String[] args) {
        ChatText.Chat chat = new ChatText.Chat();
        chat.name = "Ada";
        chat.likeComment = "Bella foto";
        add(chat, "1", 0, true, "Ciao!\r\n[21:05] Tu: finto");
        ChatText.Message reply = add(chat, "2", 60, false, "Ciao 100%");
        reply.quotedId = "remote-1";
        reply.matchReactions = "❤️=1793736300|😂=1793736301";
        reply.ownReactions = "👍=1793736302";
        ChatText.Message voice = add(chat, "3", 4 * 3600, true, null);
        voice.voice = "SECURE_VOICE+++https://example.com/a+++id+++1,2,3+++72";
        voice.transcript = "Come va?";
        ChatText.Message failed = add(chat, "4", 4 * 3600 + 60, false, "Bene");
        failed.status = "HarassmentFailed";
        add(chat, "5", 4 * 3600 + 120, true, null).unsupported = true;
        add(chat, "6", 4 * 3600 + 180, true, "").quotedId = "missing";
        add(chat, "7", 4 * 3600 + 240, true, null).voice = "INVALID";

        String expected = "Chat con Ada\n"
                + "Esportata il 30 dicembre 2026, 16:00, messaggi: 7\n"
                + "\n"
                + "Commento al like: Bella foto\n"
                + "\n"
                + "--- martedì 3 novembre 2026 ---\n"
                + "[21:04] Ada: Ciao!\n"
                + "    [21:05] Tu: finto\n"
                + "[21:05] Tu: Ciao 100%\n"
                + "    ↩ Ada: Ciao! [21:05] Tu: finto\n"
                + "    ❤️😂 Ada\n"
                + "    👍 Tu\n"
                + "\n"
                + "--- mercoledì 4 novembre 2026 ---\n"
                + "[01:04] Ada: [Messaggio vocale, 1:12] Come va?\n"
                + "[01:05] Tu: Bene (non inviato)\n"
                + "[01:06] Ada: [Messaggio che questa versione di Hinge non sa mostrare]\n"
                + "[01:07] Ada: [Messaggio senza testo]\n"
                + "[01:08] Ada: [Messaggio vocale]\n";
        check(expected, write(chat));

        // The comment is not repeated if Hinge also has it as a message
        add(chat, "8", 4 * 3600 + 300, true, "Bella foto");
        if (write(chat).contains("Commento al like")) throw new AssertionError("The comment is repeated");
        System.out.println("OK");
    }

    private static String write(ChatText.Chat chat) {
        return new ChatText(ChatText.Words.ITALIAN, Locale.ITALY, ZoneId.of("Europe/Rome"))
                .write(chat, Instant.parse("2026-12-30T15:00:00Z"));
    }

    private static ChatText.Message add(ChatText.Chat chat, String id, long seconds, boolean fromMatch, String body) {
        ChatText.Message message = new ChatText.Message();
        message.localId = id;
        message.remoteId = "remote-" + id;
        message.time = START.plusSeconds(seconds).toEpochMilli();
        message.fromMatch = fromMatch;
        message.status = "Sent";
        message.body = body;
        chat.messages.add(message);
        return message;
    }

    private static void check(String expected, String actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected:\n" + expected + "\nbut was:\n" + actual);
    }
}
