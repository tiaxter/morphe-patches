package io.github.tiaxter.extension.hinge;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsetsController;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A screen with a title and a back button above its content. */
abstract class FullScreenDialog extends Dialog {

    // The tags of the decor view that Compose finds its owners in, by the names of their ids in AndroidX
    private static final String[] OWNERS = {
            "view_tree_lifecycle_owner", "view_tree_view_model_store_owner", "view_tree_saved_state_registry_owner",
            "view_tree_on_back_pressed_dispatcher_owner", "view_tree_navigation_event_dispatcher_owner"
    };

    // The colours of Hinge, which has no dark theme
    static final int TEXT = 0xFF1A1A1A;
    static final int SECONDARY = 0xFF757575;
    static final int BACKGROUND = 0xFFFFFEFD;
    static final int PLACEHOLDER = 0xFFEBE5EC;
    static final int ACCENT = 0xFF67295F;
    /** The corners of the photos of a profile, in dp. */
    static final int RADIUS = 10;
    /** How much of the empty space above a profile to hide, in dp. */
    private static final int PROFILE_SPACE = 28;

    final Activity activity;
    final Strings strings;
    final Typeface titleFont;
    final Typeface bodyFont;
    final Typeface labelFont;
    /** Set it before {@link #setUp} to have the button of the backup, if that patch was applied. */
    boolean hasBackup;

    FullScreenDialog(Activity activity) {
        super(activity, android.R.style.Theme_DeviceDefault_Light_NoActionBar);
        this.activity = activity;
        strings = Strings.get(activity);
        titleFont = font("tiempos_headline_regular", Typeface.SERIF);
        bodyFont = font("modern_era_regular", Typeface.DEFAULT);
        labelFont = font("modern_era_medium", Typeface.DEFAULT);
    }

    /** A font of Hinge, or another one if an update removed it. */
    private Typeface font(String name, Typeface fallback) {
        int id = activity.getResources().getIdentifier(name, "font", activity.getPackageName());
        if (id == 0) return fallback;
        try {
            return activity.getResources().getFont(id);
        } catch (Resources.NotFoundException e) {
            return fallback;
        }
    }

    /**
     * {@code title} is null if the content already has one. {@code below} is a view below the title, and {@code notes}
     * one below both and as wide as the screen. They can be null.
     */
    final void setUp(String title, View below, View notes, View content) {
        ImageView back = button(Shapes.back(TEXT), strings.back);
        back.setOnClickListener(view -> dismiss());

        LinearLayout titles = new LinearLayout(activity);
        titles.setOrientation(LinearLayout.VERTICAL);
        if (title != null) {
            TextView titleView = text(title, 28);
            titleView.setTypeface(titleFont);
            titleView.setMaxLines(1);
            titleView.setEllipsize(TextUtils.TruncateAt.END);
            titleView.setAccessibilityHeading(true);
            titles.addView(titleView);
        }
        if (below != null) {
            LinearLayout.LayoutParams belowSize = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (title != null) belowSize.topMargin = dp(4);
            titles.addView(below, belowSize);
        }

        LinearLayout bar = new LinearLayout(activity);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), title == null ? 0 : dp(8), dp(16), title == null ? 0 : dp(12));
        bar.addView(back, new LinearLayout.LayoutParams(dp(52), dp(52)));
        bar.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (hasBackup && HingeBridge.isBackupEnabled()) {
            ImageView backup = button(Shapes.backup(TEXT), Backup.Texts.get(activity).title);
            backup.setOnClickListener(view -> Backup.open(activity, this));
            bar.addView(backup, new LinearLayout.LayoutParams(dp(52), dp(52)));
            bar.setPadding(dp(4), bar.getPaddingTop(), dp(4), bar.getPaddingBottom());
        }

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.VERTICAL);
        header.addView(bar);
        if (notes != null) header.addView(notes);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BACKGROUND);
        root.setFitsSystemWindows(true);
        root.setForceDarkAllowed(false);
        root.addView(header);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        if (title == null) {
            // A profile starts with an empty space, which goes behind the header
            size.topMargin = -dp(PROFILE_SPACE);
            header.setBackgroundColor(BACKGROUND);
            header.setOutlineProvider(null);
            header.setZ(1);
        }
        root.addView(content, size);

        View owner = activity.getWindow().getDecorView();
        View decor = getWindow().getDecorView();
        for (String name : OWNERS) {
            int id = activity.getResources().getIdentifier(name, "id", activity.getPackageName());
            if (id != 0) decor.setTag(id, owner.getTag(id));
        }
        setContentView(root);
        // Dark icons: the theme leaves them white, and they cannot be seen on the background
        int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        getWindow().getInsetsController().setSystemBarsAppearance(lightBars, lightBars);
        getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private ImageView button(Drawable icon, String label) {
        ImageView button = new ImageView(activity);
        button.setImageDrawable(icon);
        button.setPadding(dp(14), dp(14), dp(14), dp(14));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(PLACEHOLDER), null, null));
        button.setContentDescription(label);
        return button;
    }

    final TextView text(String text, int size) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(TEXT);
        view.setTypeface(bodyFont);
        return view;
    }

    final int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
