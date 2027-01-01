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
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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
        if (activity != null && !activity.isFinishing()) export(activity, texts, subjectId);
        return null;
    }

    // endregion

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
                } else showSaved(activity, texts, file);
            });
        });
    }

    /** Gives null if there are no messages. */
    private static Uri save(Context context, Texts texts, String id) throws IOException {
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        ChatText writer = new ChatText(texts.words, texts.isItalian ? locale : Locale.ENGLISH, ZoneId.systemDefault());
        String time = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
        Uri collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        try (ChatReader reader = new ChatReader(context)) {
            ChatText.Chat chat = reader.read(id, texts.unknown);
            if (chat.messages.isEmpty()) return null;
            byte[] text = writer.write(chat, Instant.now()).getBytes(StandardCharsets.UTF_8);
            return MediaSaver.publish(context.getContentResolver(), collection, FOLDER,
                    "Hinge_" + MediaSaver.fileName(chat.name) + "_" + time + ".txt", "text/plain",
                    out -> out.write(text));
        }
    }

    private static void showSaved(Activity activity, Texts texts, Uri file) {
        new AlertDialog.Builder(activity, THEME)
                .setMessage(texts.saved)
                .setPositiveButton(texts.share, (dialog, which) -> {
                    Intent send = new Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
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
                "Export chat", "Exporting…", "Saved in Download/Hinge",
                "Share", "There are no messages to export", "Could not export the chat", "Unknown");
        private static final Texts ITALIAN = new Texts(true, ChatText.Words.ITALIAN,
                "Esporta chat", "Esportazione in corso…", "Salvato in Download/Hinge",
                "Condividi", "Non ci sono messaggi da esportare", "Esportazione non riuscita", "Sconosciuto");

        final boolean isItalian;
        final ChatText.Words words;
        final String export;
        final String exporting;
        final String saved;
        final String share;
        final String empty;
        final String failed;
        final String unknown;

        private Texts(boolean isItalian, ChatText.Words words, String export, String exporting, String saved,
                String share, String empty, String failed, String unknown) {
            this.isItalian = isItalian;
            this.words = words;
            this.export = export;
            this.exporting = exporting;
            this.saved = saved;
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
