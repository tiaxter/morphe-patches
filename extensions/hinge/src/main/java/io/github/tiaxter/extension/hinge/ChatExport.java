package io.github.tiaxter.extension.hinge;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.Toast;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** The "Export chats" patch: adds an entry to the menu of a chat, which saves it as text. */
@SuppressWarnings("unused")
public final class ChatExport {

    private static final String TAG = "HingeExport";
    private static final String FOLDER = Environment.DIRECTORY_DOWNLOADS + "/Hinge";
    private static final int THEME = android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** The person of the chat on the screen. Main thread only. */
    private static String subjectId;
    /** Main thread only. */
    private static boolean exporting;

    private ChatExport() {
    }

    // region Called by Hinge, on the main thread

    /** Called each time that Hinge draws the top of a chat. */
    public static void onChatDrawn(String id) {
        subjectId = id;
    }

    /** Called with the entries of the menu of a chat before Hinge shows them. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void onMenuCreated(java.util.ArrayList items) {
        // Not at the end, where Hinge has the entry to report the person
        items.add(0, HingeBridge.createMenuItem(Texts.get(HistoryPatch.getActivity()).export));
    }

    /** Called when an entry is tapped. Returns null if it was ours: Hinge fails with an entry that it does not know. */
    public static Object onMenuItemClicked(Object item) {
        Activity activity = HistoryPatch.getActivity();
        Texts texts = Texts.get(activity);
        if (!item.equals(HingeBridge.createMenuItem(texts.export))) return item;
        if (activity != null && !activity.isFinishing()) choose(activity, texts, subjectId);
        return null;
    }

    // endregion

    private static void choose(Activity activity, Texts texts, String id) {
        new AlertDialog.Builder(activity, THEME)
                .setTitle(texts.export)
                .setItems(new String[]{texts.thisChat, texts.allChats},
                        (dialog, which) -> export(activity, texts, which == 0 ? id : null))
                .show();
    }

    /** Exports all the chats if {@code id} is null. */
    private static void export(Activity activity, Texts texts, String id) {
        if (exporting) return;
        exporting = true;
        Context context = activity.getApplicationContext();
        Toast.makeText(context, texts.exporting, Toast.LENGTH_SHORT).show();
        EXECUTOR.execute(() -> {
            Uri saved = null;
            boolean failed = false;
            try {
                saved = save(context, texts, id);
            } catch (IOException | RuntimeException e) {
                failed = true;
                // Not the message, which could have personal data
                Log.w(TAG, "Not exported: " + e.getClass().getName());
            }
            Uri file = saved;
            String error = failed ? texts.failed : texts.empty;
            MAIN.post(() -> {
                exporting = false;
                if (file == null) Toast.makeText(context, error, Toast.LENGTH_LONG).show();
                else if (activity.isFinishing() || activity.isDestroyed()) {
                    Toast.makeText(context, texts.saved, Toast.LENGTH_LONG).show();
                } else showSaved(activity, texts, file, id == null);
            });
        });
    }

    /** Gives null if there are no messages. */
    private static Uri save(Context context, Texts texts, String id) throws IOException {
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        ChatText writer = new ChatText(texts.words, texts.isItalian ? locale : Locale.ENGLISH, ZoneId.systemDefault());
        Instant now = Instant.now();
        String time = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
        Uri collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        try (ChatReader reader = new ChatReader(context)) {
            if (id != null) {
                ChatText.Chat chat = reader.read(id, texts.unknown);
                if (chat.messages.isEmpty()) return null;
                byte[] text = writer.write(chat, now).getBytes(StandardCharsets.UTF_8);
                return MediaSaver.publish(context.getContentResolver(), collection, FOLDER,
                        "Hinge_" + MediaSaver.fileName(chat.name) + "_" + time + ".txt", "text/plain",
                        out -> out.write(text));
            }
            List<String> people = reader.people();
            if (people.isEmpty()) return null;
            return MediaSaver.publish(context.getContentResolver(), collection, FOLDER,
                    "Hinge_" + time + ".zip", "application/zip", out -> writeAll(out, reader, people, writer, texts, now));
        }
    }

    private static void writeAll(
            OutputStream out, ChatReader reader, List<String> people, ChatText writer, Texts texts, Instant now)
            throws IOException {
        ZipOutputStream zip = new ZipOutputStream(out);
        Set<String> names = new HashSet<>();
        for (String person : people) {
            ChatText.Chat chat = reader.read(person, texts.unknown);
            if (chat.messages.isEmpty()) continue;
            // Two people can have the same name
            String base = MediaSaver.fileName(chat.name);
            String name = base;
            for (int i = 2; !names.add(name.toLowerCase(Locale.ROOT)); i++) name = base + "_" + i;
            zip.putNextEntry(new ZipEntry(name + ".txt"));
            zip.write(writer.write(chat, now).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        zip.finish();
    }

    private static void showSaved(Activity activity, Texts texts, Uri file, boolean all) {
        new AlertDialog.Builder(activity, THEME)
                .setMessage(all ? texts.saved + "\n\n" + texts.allHint : texts.saved)
                .setPositiveButton(texts.share, (dialog, which) -> {
                    Intent send = new Intent(Intent.ACTION_SEND)
                            .setType(all ? "application/zip" : "text/plain")
                            .putExtra(Intent.EXTRA_STREAM, file)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    // The chooser passes on the permission only for what is here
                    send.setClipData(ClipData.newRawUri(null, file));
                    activity.startActivity(Intent.createChooser(send, null));
                })
                .setNegativeButton(android.R.string.ok, null)
                .show();
    }

    private static final class Texts {
        private static final Texts ENGLISH = new Texts(false, ChatText.Words.ENGLISH,
                "Export chat", "This chat", "All chats", "Exporting…", "Saved in Download/Hinge",
                "It has the messages that Hinge has on this phone. If a chat is not complete, open it and export again.",
                "Share", "There are no messages to export", "Could not export the chat", "Unknown");
        private static final Texts ITALIAN = new Texts(true, ChatText.Words.ITALIAN,
                "Esporta chat", "Questa chat", "Tutte le chat", "Esportazione in corso…", "Salvato in Download/Hinge",
                "Contiene i messaggi che Hinge ha su questo telefono. Se una chat non è completa, aprila ed esporta di "
                        + "nuovo.",
                "Condividi", "Non ci sono messaggi da esportare", "Esportazione non riuscita", "Sconosciuto");

        final boolean isItalian;
        final ChatText.Words words;
        final String export;
        final String thisChat;
        final String allChats;
        final String exporting;
        final String saved;
        final String allHint;
        final String share;
        final String empty;
        final String failed;
        final String unknown;

        private Texts(boolean isItalian, ChatText.Words words, String export, String thisChat, String allChats,
                String exporting, String saved, String allHint, String share, String empty, String failed,
                String unknown) {
            this.isItalian = isItalian;
            this.words = words;
            this.export = export;
            this.thisChat = thisChat;
            this.allChats = allChats;
            this.exporting = exporting;
            this.saved = saved;
            this.allHint = allHint;
            this.share = share;
            this.empty = empty;
            this.failed = failed;
            this.unknown = unknown;
        }

        static Texts get(Context context) {
            return Strings.isItalian(context) ? ITALIAN : ENGLISH;
        }
    }
}
