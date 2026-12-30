package io.github.tiaxter.extension.hinge;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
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
import android.widget.Toast;

import java.util.Arrays;
import java.util.List;

/** The photos of a profile, to choose which ones to download. */
final class PhotosDialog extends FullScreenDialog {

    private static final int COLUMNS = 2;
    private static final int MARGIN = 16;
    private static final int GAP = 12;

    private enum State { NONE, SAVING, SAVED }

    private final String name;
    private final List<String> photos;
    private final State[] states;
    private final Adapter adapter = new Adapter();
    private TextView all;

    // Of the downloads since the last message
    private int running;
    private int saved;
    private int failed;

    PhotosDialog(Activity activity, String name, List<String> photos) {
        super(activity);
        this.name = name;
        this.photos = photos;
        states = new State[photos.size()];
        Arrays.fill(states, State.NONE);
        TextView count = text(photos.isEmpty() ? strings.noPhotos : strings.photosHint, 14);
        count.setTextColor(SECONDARY);
        setUp(name, count, null, content());
    }

    private View content() {
        GridView grid = new GridView(activity);
        grid.setNumColumns(COLUMNS);
        grid.setHorizontalSpacing(dp(GAP));
        grid.setVerticalSpacing(dp(GAP));
        grid.setPadding(dp(MARGIN), dp(4), dp(MARGIN), dp(MARGIN));
        grid.setClipToPadding(false);
        grid.setVerticalScrollBarEnabled(false);
        // The photos have a ripple of their own
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> download(position));

        all = text(strings.downloadAll, 16);
        all.setTextColor(BACKGROUND);
        all.setTypeface(labelFont);
        all.setGravity(Gravity.CENTER);
        all.setBackground(new RippleDrawable(
                ColorStateList.valueOf(0x33FFFFFF), Shapes.rounded(ACCENT, dp(26)), null));
        all.setOnClickListener(view -> {
            for (int i = 0; i < states.length; i++) download(i);
        });

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout.LayoutParams size =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        size.setMargins(dp(MARGIN), dp(8), dp(MARGIN), dp(MARGIN));
        content.addView(all, size);
        update();
        return content;
    }

    /** Does nothing if the photo is already saved. */
    private void download(int position) {
        if (states[position] != State.NONE) return;
        states[position] = State.SAVING;
        running++;
        update();
        PhotoSaver.save(activity, photos.get(position), name, position + 1, success -> {
            // After a failure it can be tried again
            states[position] = success ? State.SAVED : State.NONE;
            if (success) saved++;
            else failed++;
            if (--running == 0) {
                // Also when the screen was closed, because the download goes on
                Toast.makeText(activity.getApplicationContext(), strings.downloaded(saved, failed), Toast.LENGTH_SHORT)
                        .show();
                saved = failed = 0;
            }
            update();
        });
    }

    private void update() {
        boolean left = false;
        for (State state : states) left |= state == State.NONE;
        all.setEnabled(left);
        all.setAlpha(left ? 1 : 0.4f);
        adapter.notifyDataSetChanged();
    }

    private static final class Cell {
        ImageView photo;
        ImageView badge;
    }

    private final class Adapter extends BaseAdapter {

        @Override
        public int getCount() {
            return photos.size();
        }

        @Override
        public Object getItem(int position) {
            return photos.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View recycled, ViewGroup parent) {
            int width = (activity.getResources().getDisplayMetrics().widthPixels
                    - 2 * dp(MARGIN) - (COLUMNS - 1) * dp(GAP)) / COLUMNS;
            View view = recycled == null ? createCell(width) : recycled;
            Cell cell = (Cell) view.getTag();
            State state = states[position];
            cell.badge.setImageDrawable(state == State.SAVED ? Shapes.check(BACKGROUND) : Shapes.download(ACCENT));
            cell.badge.setBackground(Shapes.rounded(state == State.SAVED ? ACCENT : Color.WHITE, dp(18)));
            cell.badge.setAlpha(state == State.SAVING ? 0.5f : 1);
            view.setContentDescription(strings.photo(position + 1, state == State.SAVED));
            PhotoLoader.load(cell.photo, photos.get(position), width);
            return view;
        }

        private View createCell(int width) {
            Cell cell = new Cell();
            cell.photo = new ImageView(activity);
            cell.photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cell.badge = new ImageView(activity);
            cell.badge.setPadding(dp(8), dp(8), dp(8), dp(8));
            FrameLayout.LayoutParams badge =
                    new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.BOTTOM | Gravity.END);
            badge.setMargins(0, 0, dp(10), dp(10));
            badge.setMarginEnd(dp(10));

            FrameLayout view = new FrameLayout(activity);
            view.setBackground(Shapes.rounded(PLACEHOLDER, dp(RADIUS)));
            view.setClipToOutline(true);
            view.setForeground(new RippleDrawable(
                    ColorStateList.valueOf(0x33FFFFFF), null, new ColorDrawable(Color.WHITE)));
            view.addView(cell.photo);
            view.addView(cell.badge, badge);
            view.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, width));
            view.setTag(cell);
            return view;
        }
    }
}
