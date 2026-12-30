package io.github.tiaxter.extension.hinge;

import android.content.Context;
import android.content.res.Resources;

/** The texts, here and not in the resources so that the patch does not have to rebuild those of Hinge. */
final class Strings {

    private static final Strings ENGLISH = new Strings(
            "Profile history", "Back", "No profiles yet", "Could not read the history", "Like sent", "No like",
            "The full profile is not available. These are its photos.");
    private static final Strings ITALIAN = new Strings(
            "Cronologia profili", "Indietro", "Ancora nessun profilo", "Impossibile leggere la cronologia",
            "Like inviato", "Nessun like", "Il profilo completo non è disponibile. Queste sono le sue foto.");

    final String history;
    final String back;
    final String empty;
    final String error;
    final String liked;
    final String notLiked;
    final String photosOnly;

    private Strings(
            String history, String back, String empty, String error, String liked, String notLiked, String photosOnly) {
        this.history = history;
        this.back = back;
        this.empty = empty;
        this.error = error;
        this.liked = liked;
        this.notLiked = notLiked;
        this.photosOnly = photosOnly;
    }

    static Strings get(Context context) {
        Resources resources = context == null ? Resources.getSystem() : context.getResources();
        String language = resources.getConfiguration().getLocales().get(0).getLanguage();
        return language.equals("it") ? ITALIAN : ENGLISH;
    }

    String like(boolean isLiked) {
        return isLiked ? liked : notLiked;
    }
}
