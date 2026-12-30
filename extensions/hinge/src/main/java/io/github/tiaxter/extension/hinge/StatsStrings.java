package io.github.tiaxter.extension.hinge;

import android.content.Context;
import android.content.res.Resources;

/** The texts of the statistics, see {@link Strings}. */
final class StatsStrings {

    final boolean italian;
    final String title;
    final String empty;
    final String emptyHint;
    final String error;
    final String likes;
    final String matches;
    final String replies;
    final String lastDays;
    final String byWeekday;
    final String byHour;
    final String ranking;
    final String noRanking;
    final String photo;
    final String prompt;

    private StatsStrings(boolean italian) {
        this.italian = italian;
        title = italian ? "Statistiche" : "Statistics";
        empty = italian ? "Ancora nessun dato" : "Nothing yet";
        emptyHint = italian ? "I like e i match che ricevi verranno contati qui."
                : "The likes and matches that you get will be counted here.";
        error = italian ? "Impossibile leggere le statistiche" : "Could not read the statistics";
        likes = italian ? "Like ricevuti" : "Likes received";
        matches = italian ? "Match" : "Matches";
        replies = italian ? "Risposte" : "Replies";
        lastDays = italian ? "Like ricevuti negli ultimi " + Stats.DAYS + " giorni"
                : "Likes received in the last " + Stats.DAYS + " days";
        byWeekday = italian ? "Like per giorno della settimana" : "Likes by day of the week";
        byHour = italian ? "Like per ora del giorno" : "Likes by hour of the day";
        ranking = italian ? "Cosa ha portato più match" : "What brought most matches";
        noRanking = italian ? "Hinge non ha ancora indicato quali foto o prompt sono piaciuti."
                : "Hinge has not said yet which photos or prompts were liked.";
        photo = italian ? "Foto" : "Photo";
        prompt = italian ? "Prompt" : "Prompt";
    }

    static StatsStrings get(Context context) {
        Resources resources = context == null ? Resources.getSystem() : context.getResources();
        return new StatsStrings(resources.getConfiguration().getLocales().get(0).getLanguage().equals("it"));
    }

    String since(String date) {
        return (italian ? "Raccolte dal " : "Collected since ") + date;
    }

    String likes(int count) {
        return italian ? count + " like" : count + (count == 1 ? " like" : " likes");
    }

    String brought(int matches, int likes) {
        return (italian ? matches + " match" : matches + (matches == 1 ? " match" : " matches")) + " · " + likes(likes);
    }

    String matchesFromLikes(int count) {
        return italian ? count + " da like ricevuti" : count + " from likes received";
    }

    String replied(int replied, int written) {
        return italian ? replied + " su " + written + " a cui hai scritto" : replied + " of " + written + " you wrote to";
    }

    String unknownLikes(int count) {
        if (italian) {
            return count == 1 ? "Per 1 like Hinge non indica cosa è piaciuto."
                    : "Per " + count + " like Hinge non indica cosa è piaciuto.";
        }
        return "Hinge does not say what " + likes(count) + (count == 1 ? " was for." : " were for.");
    }

    String unknownChats(int count) {
        if (italian) {
            return (count == 1 ? "1 chat non è contata" : count + " chat non sono contate")
                    + " nelle risposte: aprile una volta per includerle.";
        }
        return (count == 1 ? "1 chat is" : count + " chats are")
                + " not counted in the replies: open them once to include them.";
    }

    String before(String date) {
        return italian ? "Dei like arrivati prima del " + date + " ci sono solo quelli ancora in attesa o diventati match."
                : "Of the likes from before " + date + ", only those still waiting or that became a match are here.";
    }
}
