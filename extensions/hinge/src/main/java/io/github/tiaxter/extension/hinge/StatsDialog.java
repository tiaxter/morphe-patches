package io.github.tiaxter.extension.hinge;

import android.app.Activity;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;

/** The statistics of the user's own profile. */
final class StatsDialog extends FullScreenDialog {

    private static final int MARGIN = 20;
    private static final int THUMBNAIL = 64;
    private static final int MAX_RANKED = 20;

    private final StatsStrings texts;
    private final Locale locale;

    /** {@code stats} is null if they could not be read. */
    StatsDialog(Activity activity, Stats stats) {
        super(activity);
        texts = StatsStrings.get(activity);
        // The dates in the language of the texts
        locale = texts.italian ? Locale.ITALIAN : Locale.ENGLISH;
        boolean none = stats == null || stats.isEmpty();
        hasBackup = true;
        setUp(texts.title, none ? null : secondary(texts.since(started(stats)), 14), null,
                none ? message(stats == null) : content(stats));
    }

    private String started(Stats stats) {
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
                .format(Instant.ofEpochMilli(stats.started).atZone(ZoneId.systemDefault()));
    }

    private View message(boolean error) {
        LinearLayout view = column();
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(40), 0, dp(40), dp(80));
        TextView title = text(error ? texts.error : texts.empty, 20);
        title.setTypeface(titleFont);
        title.setGravity(Gravity.CENTER);
        view.addView(title);
        if (!error) {
            TextView hint = secondary(texts.emptyHint, 15);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(0, dp(8), 0, 0);
            view.addView(hint);
        }
        return view;
    }

    private View content(Stats stats) {
        LinearLayout view = column();
        view.setPadding(dp(MARGIN), dp(4), dp(MARGIN), dp(32));

        LinearLayout tiles = new LinearLayout(activity);
        int rate = stats.replyRate();
        tiles.addView(tile(texts.likes, String.valueOf(stats.likes), null), third());
        tiles.addView(tile(texts.matches, String.valueOf(stats.matches),
                texts.matchesFromLikes(stats.matchesFromLikes)), third());
        tiles.addView(tile(texts.replies, rate < 0 ? "–" : rate + "%",
                rate < 0 ? null : texts.replied(stats.replied, stats.written)), third());
        view.addView(tiles);

        DateTimeFormatter shortDay = DateTimeFormatter.ofPattern(texts.italian ? "d MMM" : "MMM d", locale);
        DateTimeFormatter longDay = DateTimeFormatter.ofPattern(texts.italian ? "EEE d MMM" : "EEE, MMM d", locale);
        String[] days = new String[Stats.DAYS];
        // The last one is today
        for (int i = days.length - 1; i >= 0; i -= 7) days[i] = shortDay.format(stats.firstDay.plusDays(i));
        addChart(view, texts.lastDays, stats.days, days, i -> longDay.format(stats.firstDay.plusDays(i)));

        String[] weekdays = new String[7];
        for (int i = 0; i < 7; i++) weekdays[i] = DayOfWeek.of(i + 1).getDisplayName(TextStyle.SHORT, locale);
        addChart(view, texts.byWeekday, stats.weekdays, weekdays,
                i -> DayOfWeek.of(i + 1).getDisplayName(TextStyle.FULL, locale));

        String[] hours = new String[24];
        for (int i = 0; i < 24; i += 6) hours[i] = hour(i);
        addChart(view, texts.byHour, stats.hours, hours, i -> hour(i) + "–" + hour((i + 1) % 24));

        addRanking(view, stats);
        addNotes(view, stats);

        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(view);
        return scroll;
    }

    private static String hour(int hour) {
        return String.format(Locale.ROOT, "%02d:00", hour);
    }

    private View tile(String label, String value, String detail) {
        LinearLayout view = column();
        TextView number = text(value, 32);
        number.setTypeface(titleFont);
        TextView name = text(label, 13);
        name.setTypeface(labelFont);
        view.addView(number);
        view.addView(name);
        if (detail != null) view.addView(secondary(detail, 12));
        view.setPadding(0, 0, dp(8), 0);
        return view;
    }

    private void addChart(LinearLayout parent, String title, int[] values, String[] labels, IntFunction<String> name) {
        addTitle(parent, title);
        int highest = 0;
        for (int i = 1; i < values.length; i++) if (values[i] > values[highest]) highest = i;
        // Starts with the highest bar, and then has the one that is touched
        TextView value = secondary(describe(values, highest, name), 14);
        parent.addView(value);
        BarChart chart = new BarChart(activity, values, labels, bodyFont,
                i -> value.setText(describe(values, i, name)));
        StringBuilder all = new StringBuilder(title);
        for (int i = 0; i < values.length; i++) {
            if (values[i] > 0) all.append(", ").append(describe(values, i, name));
        }
        chart.setContentDescription(all);
        LinearLayout.LayoutParams size = matchWidth();
        size.topMargin = dp(8);
        parent.addView(chart, size);
    }

    private String describe(int[] values, int index, IntFunction<String> name) {
        return name.apply(index) + ": " + texts.likes(values[index]);
    }

    private void addRanking(LinearLayout parent, Stats stats) {
        addTitle(parent, texts.ranking);
        List<Stats.Ranked> ranking = stats.ranking();
        if (ranking.isEmpty()) parent.addView(secondary(texts.noRanking, 14));
        for (Stats.Ranked ranked : ranking.subList(0, Math.min(MAX_RANKED, ranking.size()))) {
            LinearLayout.LayoutParams size = matchWidth();
            size.topMargin = dp(12);
            parent.addView(ranked(ranked), size);
        }
    }

    private View ranked(Stats.Ranked ranked) {
        Stats.Item item = ranked.item;
        boolean isPhoto = !item.photo.isEmpty();

        FrameLayout picture = new FrameLayout(activity);
        picture.setBackground(Shapes.rounded(PLACEHOLDER, dp(RADIUS)));
        picture.setClipToOutline(true);
        TextView quote = text("“", 32);
        quote.setTypeface(titleFont);
        quote.setTextColor(ACCENT);
        quote.setGravity(Gravity.CENTER);
        if (!isPhoto) picture.addView(quote);
        if (isPhoto) {
            ImageView photo = new ImageView(activity);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            picture.addView(photo);
            PhotoLoader.load(photo, item.photo, dp(THUMBNAIL));
        }

        LinearLayout lines = column();
        lines.setPadding(dp(14), 0, 0, 0);
        String name = !item.title.isEmpty() ? item.title : isPhoto ? texts.photo : texts.prompt;
        TextView title = text(name, 13);
        title.setTypeface(labelFont);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        lines.addView(title);
        if (!item.text.isEmpty()) {
            TextView answer = text(item.text, 15);
            answer.setMaxLines(2);
            answer.setEllipsize(TextUtils.TruncateAt.END);
            lines.addView(answer);
        }
        lines.addView(secondary(texts.brought(ranked.matches, ranked.likes), 13));

        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(picture, new LinearLayout.LayoutParams(dp(THUMBNAIL), dp(THUMBNAIL)));
        row.addView(lines, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    private void addNotes(LinearLayout parent, Stats stats) {
        LinearLayout notes = column();
        notes.setPadding(0, dp(32), 0, 0);
        notes.addView(secondary(texts.before(started(stats)), 13));
        if (stats.unknownLikes > 0) notes.addView(secondary(texts.unknownLikes(stats.unknownLikes), 13));
        if (stats.unknownChats > 0) notes.addView(secondary(texts.unknownChats(stats.unknownChats), 13));
        for (int i = 1; i < notes.getChildCount(); i++) notes.getChildAt(i).setPadding(0, dp(6), 0, 0);
        parent.addView(notes);
    }

    private void addTitle(LinearLayout parent, String title) {
        TextView view = text(title, 20);
        view.setTypeface(titleFont);
        view.setAccessibilityHeading(true);
        view.setPadding(0, dp(32), 0, dp(2));
        parent.addView(view);
    }

    private TextView secondary(String text, int size) {
        TextView view = text(text, size);
        view.setTextColor(SECONDARY);
        return view;
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(activity);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private static LinearLayout.LayoutParams third() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
    }

    private static LinearLayout.LayoutParams matchWidth() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}
