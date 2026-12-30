package io.github.tiaxter.extension.hinge;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** What the "Profile history" and "Download photos" patches call from the code of Hinge. */
@SuppressWarnings("unused")
public final class HistoryPatch {

    private static final String TAG = "HingeHistory";

    // One thread, so that a like is always saved after the profile it is about
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static WeakReference<Activity> activity = new WeakReference<>(null);
    private static volatile HistoryStore store;
    private static volatile long appVersion;

    /** The profile on the screen. It also has the values that are the same for every profile. */
    private static volatile Object lastProfile;

    /** The profile that was last opened from a chat. */
    private static volatile Object chatProfile;

    /** The profile of the history that is open. */
    private static volatile Object openedProfile;

    private static Object openAction;
    private static Object icon;
    private static Object downloadIcon;

    /** What the download button of each photo or video does, by its address. */
    private static final Map<String, Object> DOWNLOADS = new ConcurrentHashMap<>();
    /** The addresses that are being downloaded. Main thread only. */
    private static final Set<String> DOWNLOADING = new HashSet<>();

    // From the side of a photo, in dp: next to the like button, and in its place where there is none
    private static final float NEXT_TO_LIKE = 68;
    private static final float CORNER = 10;

    private HistoryPatch() {
    }

    // region Called by Hinge

    public static void onActivityCreated(Activity created) {
        activity = new WeakReference<>(created);
        if (store != null || !HingeBridge.isHistoryEnabled()) return;
        Context context = created.getApplicationContext();
        try {
            appVersion = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).getLongVersionCode();
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
        store = new HistoryStore(context);
    }

    /**
     * Called each time that Hinge draws a profile, with the first parameters of the function that does it. Returns the
     * action of the like buttons: Hinge hides them when there is none, as in the profiles of the history.
     */
    public static Object onProfileDrawn(
            Object profile, Object p1, Object p2, Object p3, Object p4, boolean p5, Object onLike, Object screen) {
        if (profile == openedProfile) return null;
        if (((Enum<?>) screen).name().equals("Discover") && profile != lastProfile) {
            lastProfile = profile;
            addDownloads(profile);
            save(profile);
        }
        return onLike;
    }

    /** Called each time that Hinge draws the profile of a chat. It is not for the history. */
    public static void onChatProfileDrawn(Object profile) {
        if (profile == chatProfile) return;
        chatProfile = profile;
        addDownloads(profile);
    }

    /** Before Hinge draws the photos and videos of the profile, which it does after the profile. */
    private static void addDownloads(Object profile) {
        if (!HingeBridge.isDownloadEnabled() || profile == null) return;
        try {
            String name = HingeBridge.getName(profile);
            int number = 0;
            for (Object media : media(profile)) {
                number++;
                String url = mediaUrl(media);
                if (url == null || url.isEmpty()) continue;
                DOWNLOADS.put(url, new Lambdas.DownloadMedia(url, isVideo(media), name == null ? "" : name, number));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            log("read the photos", e);
        }
    }

    private static boolean isVideo(Object media) {
        String video = HingeBridge.getVideoUrl(media);
        if (video != null && !video.isEmpty()) return true;
        // Hinge also takes this as a video
        String photo = HingeBridge.getPhotoUrl(media);
        return photo != null && photo.split("\\?", 2)[0].endsWith(".mp4");
    }

    /** The address of the video, or of the photo if it is not a video. */
    private static String mediaUrl(Object media) {
        String video = HingeBridge.getVideoUrl(media);
        return video == null || video.isEmpty() ? HingeBridge.getPhotoUrl(media) : video;
    }

    /**
     * Called each time that Hinge draws a photo or a video of a profile, on any screen, after its like button.
     * Only those of Discover, of the chats and of the history have a download. {@code likeState} is an enum.
     */
    public static void onMediaDrawn(
            Object likeState, Object media, Object unused, Object modifier, Object composer) {
        if (!HingeBridge.getMediaClass().isInstance(media)) return;
        String url = mediaUrl(media);
        Object download = url == null ? null : DOWNLOADS.get(url);
        if (download == null) return;
        boolean likable = !((Enum<?>) likeState).name().equals("NonLikable");
        HingeBridge.composeDownloadButton(download, likable ? NEXT_TO_LIKE : CORNER, modifier, composer);
    }

    /** Main thread only. */
    static void download(String url, boolean video, String name, int number) {
        Activity current = activity.get();
        if (current == null || !DOWNLOADING.add(url)) return;
        Context context = current.getApplicationContext();
        Strings strings = Strings.get(current);
        // A video takes some time
        if (video) Toast.makeText(context, strings.downloading, Toast.LENGTH_SHORT).show();
        MediaSaver.save(context, url, video, name, number, saved -> {
            DOWNLOADING.remove(url);
            Toast.makeText(context, strings.downloaded(video, saved), Toast.LENGTH_SHORT).show();
        });
    }

    private static void save(Object profile) {
        run("save a profile", () -> {
            ObjectCodec.Encoded data = null;
            try {
                data = encode(profile);
            } catch (IOException | ReflectiveOperationException e) {
                // The history still shows the name and the photos
                log("encode a profile", e);
            }
            String name = HingeBridge.getName(profile);
            store.save(HingeBridge.getId(profile), name == null ? "" : name, photos(profile), appVersion, data);
        });
    }

    /** Called when Hinge saves a rating, before it sends it. */
    public static void onRating(Object rating) {
        run("save a like", () -> {
            String kind = HingeBridge.getRatingKind(rating).name();
            // A note is a like with a comment
            if (!kind.equals("Like") && !kind.equals("Note")) return;
            String id = HingeBridge.getRatedId(rating);
            store.setLiked(id);
            String comment = HingeBridge.getComment(rating);
            if (comment == null || comment.trim().isEmpty()) return;
            store.saveMessage(HingeBridge.getRatingId(rating), id, new HistoryStore.Message(
                    comment.trim(), HingeBridge.getLikedPhoto(rating), HingeBridge.getLikedQuestion(rating),
                    HingeBridge.getLikedAnswer(rating)));
        });
    }

    /** Called when Hinge deletes its database, which it does when the user logs out. */
    public static void onLogout() {
        lastProfile = null;
        chatProfile = null;
        openedProfile = null;
        DOWNLOADS.clear();
        PhotoLoader.clear();
        run("clear the history", () -> {
            Backup.beforeLogout();
            store.clear();
        });
    }

    /** Main thread only. Always the same object, so that Compose does not draw the button again. */
    public static Object getOpenAction() {
        if (openAction == null) openAction = new Lambdas.OpenHistory();
        return openAction;
    }

    /** Main thread only. */
    public static Object getIcon() {
        if (icon == null) icon = HingeBridge.createComposable(new Lambdas.HistoryIcon(), 0x74696178);
        return icon;
    }

    public static String getButtonLabel() {
        return Strings.get(activity.get()).history;
    }

    /** Main thread only. */
    public static Object getDownloadIcon() {
        if (downloadIcon == null) {
            downloadIcon = HingeBridge.createComposable(new Lambdas.DownloadIcon(), 0x7469617A);
        }
        return downloadIcon;
    }

    public static String getDownloadLabel() {
        return Strings.get(activity.get()).download;
    }

    // endregion

    /** Null if the "Profile history" patch was not applied. */
    static HistoryStore getStore() {
        return store;
    }

    /** The activity of Hinge, or null. */
    static Activity getActivity() {
        return activity.get();
    }

    /** Main thread only. */
    static void open() {
        Activity current = activity.get();
        if (current == null || current.isFinishing()) return;
        load("read the history", () -> store.list(), entries -> {
            if (!current.isFinishing() && !current.isDestroyed()) new HistoryDialog(current, entries).show();
        });
    }

    /** Main thread only. Gives null if the full profile is not available. */
    static void loadProfile(String id, Callback<Object> callback) {
        load("read a profile", () -> {
            byte[] data = store.getData(id, appVersion);
            Object shared = lastProfile;
            return data == null || shared == null ? null : decode(data, shared);
        }, profile -> {
            openedProfile = profile;
            if (profile != null) addDownloads(profile);
            callback.onResult(profile);
        });
    }

    private static List<String> photos(Object profile) throws ReflectiveOperationException {
        List<String> photos = new ArrayList<>();
        for (Object media : media(profile)) {
            String url = HingeBridge.getPhotoUrl(media);
            if (url != null && !url.isEmpty()) photos.add(url);
        }
        return photos;
    }

    /** The photos and the videos. */
    private static List<?> media(Object profile) throws ReflectiveOperationException {
        Class<?> media = HingeBridge.getMediaClass();
        for (Field field : profileFields()) {
            if (field.getType() != List.class) continue;
            List<?> values = (List<?>) field.get(profile);
            if (values != null && !values.isEmpty() && media.isInstance(values.get(0))) return values;
        }
        return new ArrayList<>();
    }

    private static ObjectCodec.Encoded encode(Object profile) throws IOException, ReflectiveOperationException {
        Class<?>[] types = profileConstructor().getParameterTypes();
        boolean[] shared = new boolean[types.length];
        // The only parameter with an interface of Hinge tells which details the account can see
        for (int i = 0; i < types.length; i++) shared[i] = types[i].isInterface() && types[i] != List.class;
        return codec().encode(profileValues(profile), types, shared);
    }

    /** Uses the constructor because a profile also keeps values that it calculates. */
    private static Object decode(byte[] data, Object shared) throws IOException, ReflectiveOperationException {
        Constructor<?> constructor = profileConstructor();
        return constructor.newInstance(
                codec().decode(data, constructor.getParameterTypes(), profileValues(shared)));
    }

    private static ObjectCodec codec() throws ClassNotFoundException {
        ClassLoader loader = HingeBridge.getProfileClass().getClassLoader();
        Map<String, Class<?>> models = new HashMap<>();
        for (String model : HingeBridge.getModels().split(",")) {
            String[] names = model.split("=");
            models.put(names[0], Class.forName(names[1], false, loader));
        }
        return new ObjectCodec(models, loader);
    }

    private static Object[] profileValues(Object profile) throws ReflectiveOperationException {
        List<Object> values = new ArrayList<>();
        for (Field field : profileFields()) values.add(field.get(profile));
        return values.toArray();
    }

    private static List<Field> profileFields() throws ReflectiveOperationException {
        List<Field> fields = new ArrayList<>();
        for (String name : HingeBridge.getProfileFields().split(",")) {
            Field field = HingeBridge.getProfileClass().getDeclaredField(name);
            field.setAccessible(true);
            fields.add(field);
        }
        return fields;
    }

    private static Constructor<?> profileConstructor() throws ReflectiveOperationException {
        int count = HingeBridge.getProfileFields().split(",").length;
        for (Constructor<?> constructor : HingeBridge.getProfileClass().getDeclaredConstructors()) {
            if (constructor.getParameterTypes().length == count) {
                constructor.setAccessible(true);
                return constructor;
            }
        }
        throw new NoSuchMethodException("No constructor with " + count + " parameters");
    }

    interface Callback<T> {
        void onResult(T result);
    }

    private interface Task {
        void run() throws Exception;
    }

    private interface Loader<T> {
        T load() throws Exception;
    }

    /** The history must never make Hinge crash, so errors are only logged. */
    private static void run(String action, Task task) {
        if (store == null) return;
        EXECUTOR.execute(() -> {
            try {
                task.run();
            } catch (Exception | LinkageError e) {
                log(action, e);
            }
        });
    }

    private static <T> void load(String action, Loader<T> loader, Callback<T> callback) {
        run(action, () -> {
            T result = null;
            try {
                result = loader.load();
            } catch (Exception | LinkageError e) {
                log(action, e);
            }
            T loaded = result;
            MAIN.post(() -> callback.onResult(loaded));
        });
    }

    /** Without the message, which could have personal data. */
    private static void log(String action, Throwable error) {
        StackTraceElement[] stack = error.getStackTrace();
        Log.w(TAG, "Could not " + action + ": " + error.getClass().getName()
                + (stack.length == 0 ? "" : " at " + stack[0]));
    }
}
