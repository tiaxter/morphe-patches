package io.github.tiaxter.extension.hinge;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Checks what {@link Stats} counts. It has no dependencies, run from extensions/hinge:
 * <pre>
 * javac -d build/check -sourcepath src/main/java src/test/java/io/github/tiaxter/extension/hinge/StatsCheck.java
 * java -cp build/check io.github.tiaxter.extension.hinge.StatsCheck
 * </pre>
 */
public final class StatsCheck {

    private static final Stats.Item PHOTO = new Stats.Item("1:a", "", "", "https://example.com/a.jpg");
    private static final Stats.Item PROMPT = new Stats.Item("2:b", "Question", "Answer", "");

    public static void main(String[] args) {
        // A Wednesday
        long now = at(2026, 12, 30, 12);
        Stats stats = new Stats(at(2026, 12, 1, 0), now);
        check(stats.isEmpty() && stats.replyRate() == -1, "empty");

        stats.add(at(2026, 12, 30, 9), false, PHOTO, false, false, false);
        stats.add(at(2026, 12, 29, 23), false, PHOTO, false, false, false);
        stats.add(at(2026, 12, 1, 0), true, PROMPT, true, true, true);
        // Before the last 30 days
        stats.add(at(2026, 11, 30, 23), false, null, false, false, false);
        // Matches that the user started
        stats.add(null, true, null, true, false, true);
        stats.add(null, true, null, true, false, true);
        stats.add(null, true, null, true, false, false);

        check(stats.likes == 4 && stats.matches == 4 && stats.matchesFromLikes == 1, "totals");
        check(stats.firstDay.equals(LocalDate.of(2026, 12, 1)), "first day");
        check(stats.days[29] == 1 && stats.days[28] == 1 && stats.days[0] == 1 && sum(stats.days) == 3, "days");
        check(stats.weekdays[2] == 1 && stats.weekdays[1] == 2 && stats.weekdays[0] == 1, "weekdays");
        check(stats.hours[9] == 1 && stats.hours[23] == 2 && stats.hours[0] == 1, "hours");
        check(stats.unknownLikes == 1 && stats.unknownChats == 1, "unknown");
        check(stats.written == 3 && stats.replied == 1 && stats.replyRate() == 33, "replies");

        List<Stats.Ranked> ranking = stats.ranking();
        check(ranking.size() == 2, "ranking");
        // A match counts more than two likes
        check(ranking.get(0).item == PROMPT && ranking.get(0).matches == 1 && ranking.get(0).likes == 1, "first");
        check(ranking.get(1).item == PHOTO && ranking.get(1).matches == 0 && ranking.get(1).likes == 2, "second");
        System.out.println("OK");
    }

    private static long at(int year, int month, int day, int hour) {
        return LocalDateTime.of(year, month, day, hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private static int sum(int[] values) {
        int sum = 0;
        for (int value : values) sum += value;
        return sum;
    }

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
    }
}
