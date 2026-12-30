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
            "Download photos", "Download all", "Tap a photo to download it", "This profile has no photos",
            "Photo saved in the gallery", "%d photos saved in the gallery", "Download failed",
            "%d saved, %d failed", "Photo %d", "saved");
    private static final Strings ITALIAN = new Strings(
            "Cronologia", "Indietro", "1 profilo", "%d profili", "Ancora nessun profilo",
            "Le persone che ti vengono mostrate compariranno qui.", "Impossibile leggere la cronologia",
            "Like inviato", "Nessun like", "Il profilo completo non è disponibile. Queste sono le sue foto.",
            "Scarica foto", "Scarica tutte", "Tocca una foto per scaricarla", "Questo profilo non ha foto",
            "Foto salvata nella galleria", "%d foto salvate nella galleria", "Download non riuscito",
            "%d salvate, %d non riuscite", "Foto %d", "salvata");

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
    final String downloadPhotos;
    final String downloadAll;
    final String photosHint;
    final String noPhotos;
    private final String savedOne;
    private final String savedMany;
    private final String notSaved;
    private final String savedSome;
    private final String photo;
    private final String saved;

    private Strings(
            String history, String back, String one, String many, String empty, String emptyHint, String error,
            String liked, String notLiked, String photosOnly, String downloadPhotos, String downloadAll,
            String photosHint, String noPhotos, String savedOne, String savedMany, String notSaved, String savedSome,
            String photo, String saved) {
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
        this.downloadPhotos = downloadPhotos;
        this.downloadAll = downloadAll;
        this.photosHint = photosHint;
        this.noPhotos = noPhotos;
        this.savedOne = savedOne;
        this.savedMany = savedMany;
        this.notSaved = notSaved;
        this.savedSome = savedSome;
        this.photo = photo;
        this.saved = saved;
    }

    static Strings get(Context context) {
        Resources resources = context == null ? Resources.getSystem() : context.getResources();
        String language = resources.getConfiguration().getLocales().get(0).getLanguage();
        return language.equals("it") ? ITALIAN : ENGLISH;
    }

    String count(int count) {
        return count == 1 ? one : String.format(Locale.ROOT, many, count);
    }

    String like(boolean isLiked) {
        return isLiked ? liked : notLiked;
    }

    /** The result of a download. */
    String downloaded(int savedCount, int failedCount) {
        if (savedCount == 0) return notSaved;
        if (failedCount > 0) return String.format(Locale.ROOT, savedSome, savedCount, failedCount);
        return savedCount == 1 ? savedOne : String.format(Locale.ROOT, savedMany, savedCount);
    }

    String photo(int number, boolean isSaved) {
        String text = String.format(Locale.ROOT, photo, number);
        return isSaved ? text + ", " + saved : text;
    }
}
