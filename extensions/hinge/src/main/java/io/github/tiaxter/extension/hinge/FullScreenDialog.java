package io.github.tiaxter.extension.hinge;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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

    final Activity activity;
    final Strings strings;
    final int textColor;
    final int secondaryColor;
    final int backgroundColor;
    final int placeholderColor;
    final int accentColor;

    FullScreenDialog(Activity activity) {
        super(activity, isNight(activity)
                ? android.R.style.Theme_DeviceDefault_NoActionBar
                : android.R.style.Theme_DeviceDefault_Light_NoActionBar);
        this.activity = activity;
        strings = Strings.get(activity);
        boolean night = isNight(activity);
        textColor = night ? 0xFFF5F5F5 : 0xFF1A1A1A;
        secondaryColor = night ? 0xFFA6A6A6 : 0xFF6B6B6B;
        backgroundColor = night ? 0xFF121212 : Color.WHITE;
        placeholderColor = night ? 0xFF2A2A2A : 0xFFEDE9E6;
        accentColor = night ? 0xFFC58BD9 : 0xFF7A2E8E;
    }

    private static boolean isNight(Activity activity) {
        int mode = activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    /** {@code below} is a view below the title, or null. */
    final void setUp(String title, View below, View content) {
        ImageView back = new ImageView(activity);
        back.setImageDrawable(Shapes.back(textColor));
        back.setPadding(dp(14), dp(14), dp(14), dp(14));
        back.setBackground(new RippleDrawable(ColorStateList.valueOf(placeholderColor), null, null));
        back.setContentDescription(strings.back);
        back.setOnClickListener(view -> dismiss());

        LinearLayout titles = new LinearLayout(activity);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = text(title, 26);
        titleView.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
        titleView.setMaxLines(1);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setAccessibilityHeading(true);
        titles.addView(titleView);
        if (below != null) {
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            size.topMargin = dp(4);
            titles.addView(below, size);
        }

        LinearLayout bar = new LinearLayout(activity);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), dp(8), dp(16), dp(12));
        bar.addView(back, new LinearLayout.LayoutParams(dp(52), dp(52)));
        bar.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(backgroundColor);
        root.setFitsSystemWindows(true);
        root.addView(bar);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        View owner = activity.getWindow().getDecorView();
        View decor = getWindow().getDecorView();
        for (String name : OWNERS) {
            int id = activity.getResources().getIdentifier(name, "id", activity.getPackageName());
            if (id != 0) decor.setTag(id, owner.getTag(id));
        }
        setContentView(root);
        getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    final TextView text(String text, int size) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(textColor);
        return view;
    }

    final int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
