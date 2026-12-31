package io.github.tiaxter.extension.hinge;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** What the "Profile statistics" patch calls from the code of Hinge. */
@SuppressWarnings("unused")
public final class StatsPatch {

    private static final String TAG = "HingeStats";

    // In seconds. At first for what Hinge is about to delete, then for what it saves, which it does in more than one step
    private static final int[] DELAYS = {0, 2, 15};
    private static final long LOGOUT_PAUSE = 10_000;

    private static final ScheduledExecutorService EXECUTOR = Executors.newSingleThreadScheduledExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean SCHEDULED = new AtomicBoolean();

    private static WeakReference<Activity> activity = new WeakReference<>(null);
    private static volatile StatsStore store;
    private static volatile long pausedUntil;

    private static Object openAction;
    private static Object icon;

    private StatsPatch() {
    }

    // region Called by Hinge

    public static void onActivityCreated(Activity created) {
        activity = new WeakReference<>(created);
        if (store == null) store = new StatsStore(created.getApplicationContext());
        // The messages have no event of their own: they are read when the app is left, and to show the statistics
        created.registerActivityLifecycleCallbacks(new StopListener());
        onSync();
    }

    /** Called when Hinge gets the likes, and for each match that it gets. It has not saved them yet. */
    public static void onSync() {
        if (!SCHEDULED.compareAndSet(false, true)) return;
        for (int i = 0; i < DELAYS.length; i++) {
            boolean saved = i == 1;
            EXECUTOR.schedule(() -> {
                if (saved) SCHEDULED.set(false);
                collect();
            }, DELAYS[i], TimeUnit.SECONDS);
        }
    }

    /** Called when Hinge deletes its database, which it does when the user logs out. */
    public static void onLogout() {
        // Until the database is empty
        pausedUntil = SystemClock.elapsedRealtime() + LOGOUT_PAUSE;
        EXECUTOR.execute(() -> {
            Backup.beforeLogout();
            try {
                if (store != null) store.clear();
            } catch (RuntimeException e) {
                log("clear the statistics", e);
            }
        });
    }

    /** Main thread only. Always the same object, so that Compose does not draw the button again. */
    public static Object getOpenAction() {
        if (openAction == null) openAction = new Lambdas.OpenStats();
        return openAction;
    }

    /** Main thread only. */
    public static Object getIcon() {
        if (icon == null) icon = HingeBridge.createComposable(new Lambdas.StatsIcon(), 0x7469617B);
        return icon;
    }

    public static String getButtonLabel() {
        return StatsStrings.get(activity.get()).title;
    }

    // endregion

    /** Null if the "Profile statistics" patch was not applied. */
    static StatsStore getStore() {
        return store;
    }

    /** Main thread only. */
    static void open() {
        Activity current = activity.get();
        if (current == null || current.isFinishing()) return;
        EXECUTOR.execute(() -> {
            collect();
            Stats stats = null;
            try {
                stats = store.read();
            } catch (RuntimeException e) {
                log("read the statistics", e);
            }
            Stats result = stats;
            MAIN.post(() -> {
                if (!current.isFinishing() && !current.isDestroyed()) new StatsDialog(current, result).show();
            });
        });
    }

    /** The statistics must never make Hinge crash, so errors are only logged. */
    static void collect() {
        if (store == null || SystemClock.elapsedRealtime() < pausedUntil) return;
        try {
            store.collect();
        } catch (RuntimeException e) {
            log("collect the statistics", e);
        }
    }

    /** Without the message, which could have personal data. */
    private static void log(String action, Throwable error) {
        StackTraceElement[] stack = error.getStackTrace();
        Log.w(TAG, "Could not " + action + ": " + error.getClass().getName()
                + (stack.length == 0 ? "" : " at " + stack[0]));
    }

    private static final class StopListener implements Application.ActivityLifecycleCallbacks {
        @Override
        public void onActivityStopped(Activity stopped) {
            EXECUTOR.execute(StatsPatch::collect);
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
}
