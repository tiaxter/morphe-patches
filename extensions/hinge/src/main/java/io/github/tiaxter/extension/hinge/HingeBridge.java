package io.github.tiaxter.extension.hinge;

import android.content.Context;
import android.view.View;

/**
 * The code of Hinge that the extension uses. Its names are obfuscated, so the patches find them and
 * write the body of these methods.
 */
@SuppressWarnings("unused")
public final class HingeBridge {

    private HingeBridge() {
    }

    private static UnsupportedOperationException notPatched() {
        return new UnsupportedOperationException("Not patched");
    }

    /** Whether the "Profile history" patch was applied. */
    public static boolean isHistoryEnabled() {
        return false;
    }

    /** Whether the "Download photos" patch was applied. */
    public static boolean isDownloadEnabled() {
        return false;
    }

    /** Whether the "Back up history and statistics" patch was applied. */
    public static boolean isBackupEnabled() {
        return false;
    }

    /** The id of the person of a SubjectProfile. */
    public static String getId(Object profile) {
        throw notPatched();
    }

    public static String getName(Object profile) {
        throw notPatched();
    }

    public static Class<?> getProfileClass() {
        throw notPatched();
    }

    /** The fields of SubjectProfile in the order of the parameters of its constructor, separated by commas. */
    public static String getProfileFields() {
        throw notPatched();
    }

    /** The obfuscated classes in a SubjectProfile, by their name in the source code: {@code Profile=abc,Prompt=xyz}. */
    public static String getModels() {
        throw notPatched();
    }

    /** SubjectMedia: a photo or a video. */
    public static Class<?> getMediaClass() {
        throw notPatched();
    }

    public static String getPhotoUrl(Object media) {
        throw notPatched();
    }

    /** Null or empty if the media is a photo. */
    public static String getVideoUrl(Object media) {
        throw notPatched();
    }

    /** The id of the person that a PendingRating is about. */
    public static String getRatedId(Object rating) {
        throw notPatched();
    }

    /** The kind of a PendingRating, an enum with Like, Note, Skip and others. */
    public static Enum<?> getRatingKind(Object rating) {
        throw notPatched();
    }

    /** The id of a PendingRating, which is unique. */
    public static String getRatingId(Object rating) {
        throw notPatched();
    }

    /** The message that was written with a like, or null. */
    public static String getComment(Object rating) {
        throw notPatched();
    }

    /** The address of the photo that was liked, or null if it was something else. */
    public static String getLikedPhoto(Object rating) {
        throw notPatched();
    }

    /** The question of the answer that was liked, or null. */
    public static String getLikedQuestion(Object rating) {
        throw notPatched();
    }

    /** The answer that was liked, or null if it is not a text. */
    public static String getLikedAnswer(Object rating) {
        throw notPatched();
    }

    /** An entry of the menu of a chat. Two entries with the same title are equal. */
    public static Object createMenuItem(String title) {
        throw notPatched();
    }

    /** The composable lambda of Compose around one of {@link Lambdas}. The key only has to be unique. */
    public static Object createComposable(Object lambda, int key) {
        throw notPatched();
    }

    /**
     * Adds the button of the history to the column of buttons of Discover, which calls this with its own parameters.
     * Only the first and the last one are used.
     */
    public static void composeButton(
            Object size, Object onSnooze, Object snoozeTooltip, Object onSkip, String snoozeLabel, String skipLabel,
            Object modifier, Object composer) {
        throw notPatched();
    }

    public static void composeIcon(Object scope, Object composer, int flags) {
        throw notPatched();
    }

    /**
     * Adds a button to a photo of a profile. {@code modifier} puts it in the corner of the like button, and
     * {@code end} is its distance from the side of the photo, in dp. {@code action} is a Function0.
     */
    public static void composeDownloadButton(Object action, float end, Object modifier, Object composer) {
        throw notPatched();
    }

    public static void composeDownloadIcon(Object scope, Object composer, int flags) {
        throw notPatched();
    }

    /**
     * Adds the button of the statistics to the header of the user's own profile, which calls this with its own
     * parameters. Only the first and the last one are used.
     */
    public static void composeHeaderButton(
            Object scope, Object rowScope, Object onPreferences, Object onSettings, Object composer) {
        throw notPatched();
    }

    public static void composeStatsIcon(Object scope, Object composer, int flags) {
        throw notPatched();
    }

    /** The profile as in Discover. {@code callback} is a Function1. */
    public static void composeProfile(Object profile, Object callback, Object composer) {
        throw notPatched();
    }

    /** A ComposeView with the theme of Hinge. */
    public static View createComposeView(Context context, Object composable) {
        throw notPatched();
    }

    /** Stops the content of a ComposeView. Otherwise it runs until the activity is destroyed. */
    public static void disposeComposeView(View view) {
        throw notPatched();
    }
}
