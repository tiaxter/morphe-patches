package io.github.tiaxter.extension.hinge;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Counts likes, matches and replies. It has no Android code, see StatsCheck. */
final class Stats {

    static final int DAYS = 30;

    /** A photo or a prompt of the user. */
    static final class Item {
        /** The same for every like of the same photo or prompt. */
        final String key;
        /** The question of a prompt, or an empty text. */
        final String title;
        /** The answer of a prompt or the caption of a photo, or an empty text. */
        final String text;
        /** The address of a photo, or an empty text. */
        final String photo;

        Item(String key, String title, String text, String photo) {
            this.key = key;
            this.title = title;
            this.text = text;
            this.photo = photo;
        }
    }

    /** A photo or a prompt of the user, and what it brought. */
    static final class Ranked {
        final Item item;
        int likes;
        int matches;

        Ranked(Item item) {
            this.item = item;
        }
    }

    /** When the statistics started, in milliseconds. */
    final long started;
    /** The first of the last {@link #DAYS} days. */
    final LocalDate firstDay;
    /** The likes received in each of the last days, the last one is today. */
    final int[] days = new int[DAYS];
    /** From Monday. */
    final int[] weekdays = new int[7];
    final int[] hours = new int[24];
    int likes;
    int matches;
    /** Those who liked the user first. The likes of the others are not for something of the user. */
    int matchesFromLikes;
    /** The likes that Hinge did not say what they were for. */
    int unknownLikes;
    /** The people the user wrote to, only if it is known whether they replied. */
    int written;
    int replied;
    /** The people the user wrote to, if it is not known. */
    int unknownChats;

    private final ZoneId zone = ZoneId.systemDefault();
    private final Map<String, Ranked> items = new HashMap<>();

    Stats(long started, long now) {
        this.started = started;
        firstDay = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusDays(DAYS - 1);
    }

    /** {@code liked} is null if the user liked this person first. */
    void add(Long liked, boolean matched, Item item, boolean wrote, boolean hasReplied, boolean known) {
        if (matched) matches++;
        if (liked != null) {
            likes++;
            if (matched) matchesFromLikes++;
            ZonedDateTime time = Instant.ofEpochMilli(liked).atZone(zone);
            weekdays[time.getDayOfWeek().getValue() - 1]++;
            hours[time.getHour()]++;
            long day = ChronoUnit.DAYS.between(firstDay, time.toLocalDate());
            if (day >= 0 && day < DAYS) days[(int) day]++;
            if (item == null) {
                unknownLikes++;
            } else {
                Ranked ranked = items.computeIfAbsent(item.key, key -> new Ranked(item));
                ranked.likes++;
                if (matched) ranked.matches++;
            }
        }
        if (wrote && known) {
            written++;
            if (hasReplied) replied++;
        } else if (wrote) {
            unknownChats++;
        }
    }

    /** The photos and prompts with most matches first, then those with most likes. */
    List<Ranked> ranking() {
        List<Ranked> ranking = new ArrayList<>(items.values());
        ranking.sort(Comparator.comparingInt((Ranked ranked) -> -ranked.matches)
                .thenComparingInt(ranked -> -ranked.likes)
                .thenComparing(ranked -> ranked.item.key));
        return ranking;
    }

    boolean isEmpty() {
        return likes == 0 && matches == 0;
    }

    /** The share of people who replied, from 0 to 100, or -1 if there are none. */
    int replyRate() {
        return written == 0 ? -1 : Math.round(100f * replied / written);
    }
}
