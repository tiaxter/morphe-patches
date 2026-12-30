package io.github.tiaxter.extension.hinge;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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
    final int backgroundColor;
    final int placeholderColor;

    FullScreenDialog(Activity activity) {
        super(activity, isNight(activity)
                ? android.R.style.Theme_DeviceDefault_NoActionBar
                : android.R.style.Theme_DeviceDefault_Light_NoActionBar);
        this.activity = activity;
        strings = Strings.get(activity);
        boolean night = isNight(activity);
        textColor = night ? Color.WHITE : Color.BLACK;
        backgroundColor = night ? Color.BLACK : Color.WHITE;
        placeholderColor = night ? 0xFF333333 : 0xFFDDDDDD;
    }

    private static boolean isNight(Activity activity) {
        int mode = activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    /** {@code subtitle} can be null. */
    final void setUp(String title, String subtitle, View content) {
        TextView back = text("←", 24);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription(strings.back);
        back.setOnClickListener(view -> dismiss());

        LinearLayout titles = new LinearLayout(activity);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = text(title, 20);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titles.addView(titleView);
        if (subtitle != null) titles.addView(text(subtitle, 14));

        LinearLayout bar = new LinearLayout(activity);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(back, new LinearLayout.LayoutParams(dp(56), dp(56)));
        bar.addView(titles);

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
