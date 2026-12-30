package io.github.tiaxter.extension.hinge;

import android.content.Context;
import android.content.res.Resources;

import java.util.Locale;

/** The texts, here and not in the resources so that the patch does not have to rebuild those of Hinge. */
final class Strings {

    private static final Strings ENGLISH = new Strings(
            "Profile history", "Back", "1 profile", "%d profiles", "No profiles yet",
            "The people you are shown will appear here.", "Could not read the history", "Like sent", "No like",
            "The full profile is not available. These are its photos.",
            "Download", "Downloading the video…", "Photo saved in the gallery", "Photo not downloaded",
            "Video saved in the gallery", "Video not downloaded", "Your message");
    private static final Strings ITALIAN = new Strings(
            "Cronologia", "Indietro", "1 profilo", "%d profili", "Ancora nessun profilo",
            "Le persone che ti vengono mostrate compariranno qui.", "Impossibile leggere la cronologia",
            "Like inviato", "Nessun like", "Il profilo completo non è disponibile. Queste sono le sue foto.",
            "Scarica", "Download del video in corso…", "Foto salvata nella galleria", "Foto non scaricata",
            "Video salvato nella galleria", "Video non scaricato", "Il tuo messaggio");

    final String history;
    final String back;
    private final String one;
    private final String many;
    final String empty;
    final String emptyHint;
    final String error;
    final String liked;
    final String notLiked;
    final String photosOnly;
    final String download;
    final String downloading;
    private final String photoSaved;
    private final String photoNotSaved;
    private final String videoSaved;
    private final String videoNotSaved;
    final String message;

    private Strings(
            String history, String back, String one, String many, String empty, String emptyHint, String error,
            String liked, String notLiked, String photosOnly, String download, String downloading,
            String photoSaved, String photoNotSaved, String videoSaved, String videoNotSaved,
            String message) {
        this.history = history;
        this.back = back;
        this.one = one;
        this.many = many;
        this.empty = empty;
        this.emptyHint = emptyHint;
        this.error = error;
        this.liked = liked;
        this.notLiked = notLiked;
        this.photosOnly = photosOnly;
        this.download = download;
        this.downloading = downloading;
        this.photoSaved = photoSaved;
        this.photoNotSaved = photoNotSaved;
        this.videoSaved = videoSaved;
        this.videoNotSaved = videoNotSaved;
        this.message = message;
    }

    static Strings get(Context context) {
        return isItalian(context) ? ITALIAN : ENGLISH;
    }

    static boolean isItalian(Context context) {
        Resources resources = context == null ? Resources.getSystem() : context.getResources();
        String language = resources.getConfiguration().getLocales().get(0).getLanguage();
        return language.equals("it");
    }

    String count(int count) {
        return count == 1 ? one : String.format(Locale.ROOT, many, count);
    }

    String like(boolean isLiked) {
        return isLiked ? liked : notLiked;
    }

    /** The result of a download. */
    String downloaded(boolean video, boolean saved) {
        if (video) return saved ? videoSaved : videoNotSaved;
        return saved ? photoSaved : photoNotSaved;
    }
}
