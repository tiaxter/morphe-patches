package io.github.tiaxter.extension.hinge;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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

    private final List<HistoryStore.Entry> entries;
    private boolean opening;

    /** {@code entries} is null if they could not be read. */
    HistoryDialog(Activity activity, List<HistoryStore.Entry> entries) {
        super(activity);
        this.entries = entries;
        setUp(strings.history, null, entries == null || entries.isEmpty() ? message() : grid());
    }

    private View message() {
        TextView view = text(entries == null ? strings.error : strings.empty, 16);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    private View grid() {
        GridView grid = new GridView(activity);
        grid.setNumColumns(COLUMNS);
        grid.setHorizontalSpacing(dp(12));
        grid.setVerticalSpacing(dp(12));
        grid.setPadding(dp(12), dp(12), dp(12), dp(12));
        grid.setClipToPadding(false);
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
    }

    private final class Adapter extends BaseAdapter {

        private final int photoSize = activity.getResources().getDisplayMetrics().widthPixels / COLUMNS;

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
            card.name.setText(entry.liked ? entry.name + " ♥" : entry.name);
            view.setContentDescription(entry.name + ", " + strings.like(entry.liked));
            PhotoLoader.load(card.photo, entry.photos.isEmpty() ? null : entry.photos.get(0), photoSize);
            return view;
        }

        private View createCard() {
            Card card = new Card();
            card.initial = text("", 40);
            card.initial.setGravity(Gravity.CENTER);
            card.initial.setBackgroundColor(placeholderColor);
            card.photo = new ImageView(activity);
            card.photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.name = text("", 16);
            card.name.setPadding(dp(4), dp(6), dp(4), dp(6));
            card.name.setMaxLines(1);

            FrameLayout photo = new FrameLayout(activity);
            photo.addView(card.initial);
            photo.addView(card.photo);

            LinearLayout view = new LinearLayout(activity);
            view.setOrientation(LinearLayout.VERTICAL);
            view.addView(photo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, photoSize));
            view.addView(card.name);
            view.setTag(card);
            return view;
        }
    }
}
