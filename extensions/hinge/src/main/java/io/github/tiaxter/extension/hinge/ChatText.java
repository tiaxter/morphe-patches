package io.github.tiaxter.extension.hinge;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Writes a chat as text. It does not use Android, so that ChatTextCheck can run it. */
final class ChatText {

    /** What Hinge has saved for a message. The fields are null when Hinge has nothing there. */
    static final class Message {
        String localId;
        String remoteId;
        /** In milliseconds. */
        long time;
        boolean fromMatch;
        String status;
        String body;
        String voice;
        String transcript;
        String quotedId;
        boolean unsupported;
        String matchReactions;
        String ownReactions;
    }

    static final class Chat {
        String name;
        /** What was written with the like that the match sent, or null. */
        String likeComment;
        /** The oldest first. */
        final List<Message> messages = new ArrayList<>();
    }

    private static final String INDENT = "    ";
    private static final int MAX_QUOTE = 80;

    private final Words words;
    private final Locale locale;
    private final ZoneId zone;

    ChatText(Words words, Locale locale, ZoneId zone) {
        this.words = words;
        this.locale = locale;
        this.zone = zone;
    }

    /** The texts of the file, in the language of the device. */
    static final class Words {
        final String title;
        final String exported;
        final String likeComment;
        final String you;
        final String voice;
        final String unsupported;
        final String noText;
        final String notSent;

        private Words(String title, String exported, String likeComment, String you, String voice, String unsupported,
                String noText, String notSent) {
            this.title = title;
            this.exported = exported;
            this.likeComment = likeComment;
            this.you = you;
            this.voice = voice;
            this.unsupported = unsupported;
            this.noText = noText;
            this.notSent = notSent;
        }

        static final Words ENGLISH = new Words("Chat with %s", "Exported on %s, messages: %d", "Comment on the like",
                "You", "Voice message", "Message that this version of Hinge cannot show", "Message without text",
                "not sent");
        static final Words ITALIAN = new Words("Chat con %s", "Esportata il %s, messaggi: %d", "Commento al like",
                "Tu", "Messaggio vocale", "Messaggio che questa versione di Hinge non sa mostrare",
                "Messaggio senza testo", "non inviato");
    }

    String write(Chat chat, Instant now) {
        DateTimeFormatter dateTime = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", locale);
        DateTimeFormatter day = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale);
        DateTimeFormatter hour = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
        StringBuilder text = new StringBuilder();
        text.append(String.format(locale, words.title, chat.name)).append('\n');
        text.append(String.format(locale, words.exported, dateTime.format(now.atZone(zone)), chat.messages.size()))
                .append('\n');

        Map<String, Message> byId = new HashMap<>();
        boolean commentIsMessage = false;
        for (Message message : chat.messages) {
            byId.put(message.localId, message);
            if (!isEmpty(message.remoteId)) byId.put(message.remoteId, message);
            if (chat.likeComment != null && chat.likeComment.equals(message.body)) commentIsMessage = true;
        }
        if (!isEmpty(chat.likeComment) && !commentIsMessage) {
            text.append('\n').append(words.likeComment).append(": ").append(indent(chat.likeComment)).append('\n');
        }

        LocalDate last = null;
        for (Message message : chat.messages) {
            ZonedDateTime time = Instant.ofEpochMilli(message.time).atZone(zone);
            if (!time.toLocalDate().equals(last)) {
                last = time.toLocalDate();
                text.append("\n--- ").append(day.format(last)).append(" ---\n");
            }
            text.append('[').append(hour.format(time)).append("] ").append(author(message.fromMatch, chat))
                    .append(": ").append(indent(content(message)));
            // Hinge has more than one status for this
            if (message.status != null && message.status.endsWith("Failed")) {
                text.append(" (").append(words.notSent).append(')');
            }
            text.append('\n');
            Message quoted = isEmpty(message.quotedId) ? null : byId.get(message.quotedId);
            if (quoted != null) {
                text.append(INDENT).append("↩ ").append(author(quoted.fromMatch, chat)).append(": ")
                        .append(shorten(content(quoted))).append('\n');
            }
            appendReactions(text, message.matchReactions, chat.name);
            appendReactions(text, message.ownReactions, words.you);
        }
        return text.toString();
    }

    private String author(boolean fromMatch, Chat chat) {
        return fromMatch ? chat.name : words.you;
    }

    private String content(Message message) {
        if (!isEmpty(message.voice)) {
            String voice = "[" + words.voice + duration(message.voice) + "]";
            return isEmpty(message.transcript) ? voice : voice + " " + message.transcript;
        }
        if (!isEmpty(message.body)) return message.body;
        return "[" + (message.unsupported ? words.unsupported : words.noText) + "]";
    }

    /** Hinge writes a voice message as values separated by "+++", and the last one is its duration in seconds. */
    private static String duration(String voice) {
        String value = voice.substring(voice.lastIndexOf('+') + 1);
        try {
            int seconds = Integer.parseInt(value);
            return String.format(Locale.ROOT, ", %d:%02d", seconds / 60, seconds % 60);
        } catch (NumberFormatException e) {
            return "";
        }
    }

    /** Hinge writes them as "emoji=time|emoji=time". */
    private static void appendReactions(StringBuilder text, String reactions, String author) {
        if (isEmpty(reactions)) return;
        StringBuilder emojis = new StringBuilder();
        for (String reaction : reactions.split("\\|")) {
            int end = reaction.lastIndexOf('=');
            if (end > 0) emojis.append(reaction, 0, end);
        }
        if (emojis.length() > 0) text.append(INDENT).append(emojis).append(' ').append(author).append('\n');
    }

    /** So that a line of a message cannot be taken for another message. */
    private static String indent(String text) {
        return text.trim().replaceAll("\\R", "\n" + INDENT);
    }

    private static String shorten(String text) {
        String line = text.trim().replaceAll("\\s+", " ");
        if (line.codePointCount(0, line.length()) <= MAX_QUOTE) return line;
        return line.substring(0, line.offsetByCodePoints(0, MAX_QUOTE)) + "…";
    }

    private static boolean isEmpty(String text) {
        return text == null || text.trim().isEmpty();
    }
}
