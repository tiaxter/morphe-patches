package io.github.tiaxter.extension.hinge;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** The profiles that were shown, the last one first. */
final class HistoryDialog extends FullScreenDialog {

    private static final int COLUMNS = 2;
    private static final int MARGIN = 16;
    private static final int GAP = 12;

    private final List<HistoryStore.Entry> entries;
    private boolean opening;

    /** {@code entries} is null if they could not be read. */
    HistoryDialog(Activity activity, List<HistoryStore.Entry> entries) {
        super(activity);
        this.entries = entries;
        boolean none = entries == null || entries.isEmpty();
        hasBackup = true;
        setUp(strings.history, none ? null : count(), null, none ? message() : grid());
    }

    private View count() {
        TextView view = text(strings.count(entries.size()), 14);
        view.setTextColor(SECONDARY);
        return view;
    }

    private View message() {
        LinearLayout view = new LinearLayout(activity);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(40), 0, dp(40), dp(80));
        TextView title = text(entries == null ? strings.error : strings.empty, 20);
        title.setTypeface(titleFont);
        title.setGravity(Gravity.CENTER);
        view.addView(title);
        if (entries != null) {
            TextView hint = text(strings.emptyHint, 15);
            hint.setTextColor(SECONDARY);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(0, dp(8), 0, 0);
            view.addView(hint);
        }
        return view;
    }

    private View grid() {
        GridView grid = new GridView(activity);
        grid.setNumColumns(COLUMNS);
        grid.setHorizontalSpacing(dp(GAP));
        grid.setVerticalSpacing(dp(GAP));
        grid.setPadding(dp(MARGIN), dp(4), dp(MARGIN), dp(MARGIN));
        grid.setClipToPadding(false);
        grid.setVerticalScrollBarEnabled(false);
        // The cards have a ripple of their own
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setAdapter(new Adapter());
        grid.setOnItemClickListener((parent, view, position, id) -> openProfile(entries.get(position)));
        return grid;
    }

    private void openProfile(HistoryStore.Entry entry) {
        if (opening) return;
        opening = true;
        HistoryPatch.loadProfile(entry.id, profile -> {
            opening = false;
            if (isShowing() && !activity.isDestroyed()) new ProfileDialog(activity, entry, profile).show();
        });
    }

    private static final class Card {
        TextView initial;
        ImageView photo;
        TextView name;
        TextView seen;
        TextView message;
        View liked;
    }

    private final class Adapter extends BaseAdapter {

        private final int width = (activity.getResources().getDisplayMetrics().widthPixels
                - 2 * dp(MARGIN) - (COLUMNS - 1) * dp(GAP)) / COLUMNS;

        @Override
        public int getCount() {
            return entries.size();
        }

        @Override
        public Object getItem(int position) {
            return entries.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View recycled, ViewGroup parent) {
            View view = recycled == null ? createCard() : recycled;
            Card card = (Card) view.getTag();
            HistoryStore.Entry entry = entries.get(position);
            // Behind the photo, so it shows when there is none or it does not load
            card.initial.setText(entry.name.isEmpty()
                    ? "?" : entry.name.substring(0, entry.name.offsetByCodePoints(0, 1)));
            CharSequence seen = DateUtils.getRelativeTimeSpanString(
                    entry.seen, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
            card.name.setText(entry.name);
            card.seen.setText(seen);
            String message = entry.messages.isEmpty() ? null : entry.messages.get(0).text;
            card.message.setText(message);
            card.message.setVisibility(message == null ? View.GONE : View.VISIBLE);
            card.liked.setVisibility(entry.liked ? View.VISIBLE : View.GONE);
            view.setContentDescription(entry.name + ", " + strings.like(entry.liked) + ", " + seen
                    + (message == null ? "" : ", " + strings.message + ": " + message));
            PhotoLoader.load(card.photo, entry.photos.isEmpty() ? null : entry.photos.get(0), width);
            return view;
        }

        private View createCard() {
            Card card = new Card();
            card.initial = text("", 48);
            card.initial.setTypeface(titleFont);
            card.initial.setTextColor(SECONDARY);
            card.initial.setGravity(Gravity.CENTER);
            card.photo = new ImageView(activity);
            card.photo.setScaleType(ImageView.ScaleType.CENTER_CROP);

            card.name = text("", 20);
            card.name.setTextColor(Color.WHITE);
            card.name.setTypeface(titleFont);
            card.name.setMaxLines(1);
            card.name.setEllipsize(TextUtils.TruncateAt.END);
            card.seen = text("", 12);
            card.seen.setTextColor(0xE6FFFFFF);
            card.seen.setMaxLines(1);
            card.seen.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout caption = new LinearLayout(activity);
            caption.setOrientation(LinearLayout.VERTICAL);
            caption.setBackground(Shapes.scrim());
            caption.setPadding(dp(12), dp(36), dp(12), dp(10));
            caption.addView(card.name);
            caption.addView(card.seen);
            card.message = text("", 13);
            card.message.setTextColor(Color.WHITE);
            card.message.setMaxLines(2);
            card.message.setEllipsize(TextUtils.TruncateAt.END);
            card.message.setPadding(0, dp(4), 0, 0);
            caption.addView(card.message);

            ImageView heart = new ImageView(activity);
            heart.setImageDrawable(Shapes.heart(ACCENT));
            heart.setBackground(Shapes.rounded(Color.WHITE, dp(16)));
            heart.setPadding(dp(8), dp(8), dp(8), dp(8));
            card.liked = heart;
            FrameLayout.LayoutParams badge = new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.TOP | Gravity.END);
            badge.setMargins(0, dp(10), dp(10), 0);
            badge.setMarginEnd(dp(10));

            FrameLayout view = new FrameLayout(activity);
            view.setBackground(Shapes.rounded(PLACEHOLDER, dp(RADIUS)));
            view.setClipToOutline(true);
            view.setForeground(new RippleDrawable(
                    ColorStateList.valueOf(0x33FFFFFF), null, new ColorDrawable(Color.WHITE)));
            view.addView(card.initial);
            view.addView(card.photo);
            view.addView(caption, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
            view.addView(heart, badge);
            view.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, width * 5 / 4));
            view.setTag(card);
            return view;
        }
    }
}
