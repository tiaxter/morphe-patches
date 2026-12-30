package io.github.tiaxter.extension.hinge;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.app.Dialog;
import android.app.Fragment;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.text.format.DateUtils;
import android.util.Log;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The "Back up history and statistics" patch. The backups are in Download/Hinge, because Android does not delete them
 * with the app. An app that is installed again cannot read them on its own, so the user has to choose the file.
 */
@SuppressWarnings({"unused", "deprecation"})
public final class Backup {

    private static final String TAG = "HingeBackup";
    private static final String FOLDER = Environment.DIRECTORY_DOWNLOADS + "/Hinge";
    private static final String TYPE = "application/zip";
    private static final int THEME = android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
    // Hinge is also left for a moment to choose a photo or to share something
    private static final long INTERVAL = 60_000;
    // Both the history and the statistics are deleted on logout, each on its own thread
    private static final long LOGOUT = 60_000;

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** The screen that the backup was opened from: what it shows is old after a restore. Main thread only. */
    private static WeakReference<Dialog> screen = new WeakReference<>(null);
    private static volatile Context context;
    private static long lastLogout;

    private Backup() {
    }

    // region Called by Hinge

    public static void onActivityCreated(Activity created) {
        context = created.getApplicationContext();
        created.registerActivityLifecycleCallbacks(new StopListener());
    }

    // endregion

    /**
     * Called before the history and the statistics are deleted, by both and not on the main thread. The backup is kept,
     * and the next one is another file: otherwise the few profiles seen after a new login would replace it.
     */
    static synchronized void beforeLogout() {
        if (!HingeBridge.isBackupEnabled() || context == null) return;
        long now = System.currentTimeMillis();
        if (Math.abs(now - lastLogout) < LOGOUT) return;
        lastLogout = now;
        try {
            State state = new State(context);
            if (state.isAutomatic()) saveAutomatic(state);
            state.forgetFile();
        } catch (IOException | RuntimeException e) {
            log("back up before the logout", e);
        }
    }

    private static synchronized void onStop() {
        try {
            State state = new State(context);
            if (!state.isAutomatic() || Math.abs(System.currentTimeMillis() - state.time()) < INTERVAL) return;
            StatsPatch.collect();
            saveAutomatic(state);
        } catch (IOException | RuntimeException e) {
            log("back up", e);
        }
    }

    /** The last backup is only deleted when the new one is complete. */
    private static void saveAutomatic(State state) throws IOException {
        String name = fileName("Hinge_backup_");
        Uri file = save(name);
        if (file == null) return;
        String oldFile = state.file();
        String oldName = state.name();
        state.setFile(file.toString(), name);
        if (oldFile == null) return;
        try {
            // With the name, so that a file that the user renamed is kept
            context.getContentResolver().delete(
                    Uri.parse(oldFile), MediaStore.MediaColumns.DISPLAY_NAME + " = ?", new String[]{oldName});
        } catch (RuntimeException e) {
            log("delete the old backup", e);
        }
    }

    private static String fileName(String prefix) {
        return prefix + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date()) + ".zip";
    }

    /** Gives null if there is nothing to save. */
    private static Uri save(String name) throws IOException {
        HistoryStore history = HistoryPatch.getStore();
        StatsStore stats = StatsPatch.getStore();
        if ((history == null || history.isEmpty()) && (stats == null || stats.isEmpty())) return null;
        return MediaSaver.publish(context.getContentResolver(),
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), FOLDER, name, TYPE,
                out -> BackupFile.write(out, history, stats));
    }

    // region The dialogs, on the main thread

    static void open(Activity activity, Dialog from) {
        screen = new WeakReference<>(from);
        EXECUTOR.execute(() -> {
            State state = new State(context);
            boolean automatic = state.isAutomatic();
            long time = state.time();
            MAIN.post(() -> {
                if (isOpen(activity)) show(activity, automatic, time);
            });
        });
    }

    private static boolean isOpen(Activity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }

    private static void show(Activity activity, boolean automatic, long time) {
        Texts texts = Texts.get(activity);
        float density = activity.getResources().getDisplayMetrics().density;
        // The context of the dialog has its colours, that of Hinge does not
        AlertDialog.Builder builder = new AlertDialog.Builder(activity, THEME);
        LinearLayout view = new LinearLayout(builder.getContext());
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPadding(Math.round(24 * density), Math.round(12 * density), Math.round(24 * density), 0);
        Switch toggle = new Switch(builder.getContext());
        toggle.setText(texts.automatic);
        toggle.setTextSize(16);
        toggle.setChecked(automatic);
        toggle.setMinHeight(Math.round(48 * density));
        toggle.setOnCheckedChangeListener((button, checked) -> EXECUTOR.execute(() -> setAutomatic(checked)));
        view.addView(toggle);
        TextView about = new TextView(builder.getContext());
        String last = time == 0 ? texts.never : texts.last + DateUtils.formatDateTime(activity, time,
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_MONTH);
        about.setText(last + "\n\n" + texts.about);
        about.setTextSize(14);
        view.addView(about);
        builder.setTitle(texts.title)
                .setView(view)
                .setPositiveButton(texts.export, (dialog, which) -> export(activity, texts))
                .setNegativeButton(texts.restore, (dialog, which) -> choose(activity, texts))
                .setNeutralButton(texts.close, null)
                .show();
    }

    private static synchronized void setAutomatic(boolean automatic) {
        try {
            new State(context).setAutomatic(automatic);
        } catch (IOException e) {
            log("save the choice", e);
        }
    }

    private static void export(Activity activity, Texts texts) {
        EXECUTOR.execute(() -> {
            Uri saved = null;
            String error = texts.empty;
            try {
                StatsPatch.collect();
                saved = save(fileName("Hinge_export_"));
            } catch (IOException | RuntimeException e) {
                error = texts.notExported;
                log("export", e);
            }
            Uri file = saved;
            String message = file == null ? error : texts.exported;
            MAIN.post(() -> {
                if (file == null || !isOpen(activity)) {
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show();
                    return;
                }
                new AlertDialog.Builder(activity, THEME)
                        .setMessage(message)
                        .setPositiveButton(texts.share, (dialog, which) -> share(activity, file))
                        .setNegativeButton(android.R.string.ok, null)
                        .show();
            });
        });
    }

    private static void share(Activity activity, Uri file) {
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType(TYPE)
                .putExtra(Intent.EXTRA_STREAM, file)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        // The chooser passes on the permission only for what is here
        send.setClipData(ClipData.newRawUri(null, file));
        activity.startActivity(Intent.createChooser(send, null));
    }

    private static void choose(Activity activity, Texts texts) {
        if (!isOpen(activity)) return;
        Toast.makeText(context, texts.choose, Toast.LENGTH_LONG).show();
        activity.getFragmentManager().beginTransaction().add(new Picker(), TAG).commitAllowingStateLoss();
    }

    private static void restore(Uri file) {
        EXECUTOR.execute(() -> {
            BackupFile.Restored result = null;
            try (InputStream in = context.getContentResolver().openInputStream(file)) {
                if (in == null) throw new IOException("Not opened");
                result = BackupFile.read(in, HistoryPatch.getStore(), StatsPatch.getStore());
            } catch (IOException | RuntimeException e) {
                log("restore", e);
            }
            BackupFile.Restored restored = result;
            MAIN.post(() -> {
                Activity activity = HistoryPatch.getActivity();
                Texts texts = Texts.get(activity);
                String message = restored == null ? texts.notRestored : texts.restored(restored);
                Dialog old = screen.get();
                if (!isOpen(activity)) {
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show();
                    return;
                }
                if (restored != null && old != null && old.isShowing()) old.dismiss();
                new AlertDialog.Builder(activity, THEME)
                        .setMessage(message)
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            });
        });
    }

    // endregion

    /** Gets the file that the user chooses, with no change to the activity of Hinge. Android creates it again itself. */
    public static final class Picker extends Fragment {
        @Override
        public void onCreate(Bundle state) {
            super.onCreate(state);
            if (state != null) return;
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*")
                    // Some apps do not know what a ZIP is
                    .putExtra(Intent.EXTRA_MIME_TYPES,
                            new String[]{TYPE, "application/x-zip-compressed", "application/octet-stream"})
                    .putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(
                            "com.android.externalstorage.documents", "primary:" + FOLDER));
            try {
                startActivityForResult(intent, 1);
            } catch (ActivityNotFoundException e) {
                log("choose a file", e);
                remove();
            }
        }

        @Override
        public void onActivityResult(int request, int result, Intent data) {
            remove();
            if (result == Activity.RESULT_OK && data != null && data.getData() != null) restore(data.getData());
        }

        private void remove() {
            getFragmentManager().beginTransaction().remove(this).commitAllowingStateLoss();
        }
    }

    /** Whether the backup is automatic, and the last file. Android must not restore it, because the file is then lost. */
    private static final class State {
        private final File file;
        private final Properties values = new Properties();

        State(Context context) {
            file = new File(context.getNoBackupFilesDir(), "tiaxter_backup.properties");
            if (!file.exists()) return;
            try (InputStream in = new FileInputStream(file)) {
                values.load(in);
            } catch (IOException | RuntimeException e) {
                log("read the last backup", e);
            }
        }

        boolean isAutomatic() {
            return !"false".equals(values.getProperty("automatic"));
        }

        void setAutomatic(boolean automatic) throws IOException {
            values.setProperty("automatic", String.valueOf(automatic));
            store();
        }

        /** When the last backup was made, or 0. */
        long time() {
            try {
                return Long.parseLong(values.getProperty("time", "0"));
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        String file() {
            return values.getProperty("file");
        }

        String name() {
            return values.getProperty("name", "");
        }

        void setFile(String uri, String name) throws IOException {
            values.setProperty("file", uri);
            values.setProperty("name", name);
            values.setProperty("time", String.valueOf(System.currentTimeMillis()));
            store();
        }

        void forgetFile() throws IOException {
            values.remove("file");
            values.remove("name");
            store();
        }

        private void store() throws IOException {
            try (OutputStream out = new FileOutputStream(file)) {
                values.store(out, null);
            }
        }
    }

    /** Without the message, which could have personal data. */
    private static void log(String action, Throwable error) {
        Log.w(TAG, "Could not " + action + ": " + error.getClass().getName());
    }

    private static final class StopListener implements Application.ActivityLifecycleCallbacks {
        @Override
        public void onActivityStopped(Activity stopped) {
            EXECUTOR.execute(Backup::onStop);
        }

        @Override
        public void onActivityCreated(Activity created, Bundle state) {
        }

        @Override
        public void onActivityStarted(Activity started) {
        }

        @Override
        public void onActivityResumed(Activity resumed) {
        }

        @Override
        public void onActivityPaused(Activity paused) {
        }

        @Override
        public void onActivitySaveInstanceState(Activity saved, Bundle state) {
        }

        @Override
        public void onActivityDestroyed(Activity destroyed) {
        }
    }

    static final class Texts {
        private final boolean italian;
        final String title;
        final String automatic;
        final String last;
        final String never;
        final String about;
        final String export;
        final String restore;
        final String close;
        final String exported;
        final String notExported;
        final String empty;
        final String share;
        final String choose;
        final String notRestored;

        private Texts(boolean italian) {
            this.italian = italian;
            title = italian ? "Backup" : "Backup";
            automatic = italian ? "Backup automatico" : "Automatic backup";
            last = italian ? "Ultimo: " : "Last one: ";
            never = italian ? "Non ancora eseguito" : "Not made yet";
            about = italian
                    ? "Cronologia e statistiche vengono salvate in Download/Hinge quando esci da Hinge, e restano lì "
                    + "anche se disinstalli l'app. Dopo averla reinstallata, tocca Ripristina e scegli il file.\n\n"
                    + "Il file non è protetto: chi può leggere i tuoi download può vedere le persone che contiene."
                    : "The history and the statistics are saved in Download/Hinge when you leave Hinge, and stay there "
                    + "even if you uninstall the app. After you install it again, tap Restore and choose the file.\n\n"
                    + "The file is not protected: whoever can read your downloads can see the people in it.";
            export = italian ? "Esporta" : "Export";
            restore = italian ? "Ripristina" : "Restore";
            close = italian ? "Chiudi" : "Close";
            exported = italian ? "Salvato in Download/Hinge" : "Saved in Download/Hinge";
            notExported = italian ? "Esportazione non riuscita" : "Could not export";
            empty = italian ? "Non c'è ancora niente da esportare" : "There is nothing to export yet";
            share = italian ? "Condividi" : "Share";
            choose = italian ? "Scegli un file Hinge_backup o Hinge_export"
                    : "Choose a Hinge_backup or Hinge_export file";
            notRestored = italian ? "Questo file non è un backup di Hinge, oppure è danneggiato. Non è cambiato niente."
                    : "This file is not a backup of Hinge, or it is damaged. Nothing was changed.";
        }

        static Texts get(Context context) {
            return new Texts(Strings.isItalian(context));
        }

        String restored(BackupFile.Restored restored) {
            int profiles = restored.profiles;
            int people = restored.people;
            if (italian) {
                return "Ripristino completato.\n\nCronologia: " + profiles + (profiles == 1 ? " profilo" : " profili")
                        + "\nStatistiche: " + people + (people == 1 ? " persona" : " persone");
            }
            return "Restored.\n\nHistory: " + profiles + (profiles == 1 ? " profile" : " profiles")
                    + "\nStatistics: " + people + (people == 1 ? " person" : " people");
        }
    }
}
