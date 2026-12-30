package io.github.tiaxter.extension.hinge;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** A profile of the history: it can only be read. */
final class ProfileDialog extends FullScreenDialog {

    private final View composeView;

    /** {@code profile} is null if only the name and the photos are available. */
    ProfileDialog(Activity activity, HistoryStore.Entry entry, Object profile) {
        super(activity);
        composeView = profile == null ? null : HingeBridge.createComposeView(
                activity, HingeBridge.createComposable(new Lambdas.ProfileContent(profile), 0x74696179));
        // Hinge writes the name at the top of the profile
        setUp(composeView == null ? entry.name : null, likeLabel(entry.liked),
                entry.messages.isEmpty() ? null : messages(entry.messages),
                composeView == null ? photos(entry) : composeView);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (composeView != null) HingeBridge.disposeComposeView(composeView);
    }

    /** A pill that says whether the person was liked. */
    private View likeLabel(boolean liked) {
        TextView label = text(strings.like(liked), 13);
        label.setTextColor(liked ? BACKGROUND : SECONDARY);
        label.setTypeface(labelFont);
        label.setGravity(Gravity.CENTER_VERTICAL);
        label.setPadding(dp(10), dp(4), dp(10), dp(4));
        label.setBackground(Shapes.rounded(liked ? ACCENT : PLACEHOLDER, dp(RADIUS)));
        if (liked) {
            Drawable heart = Shapes.heart(BACKGROUND);
            heart.setBounds(0, 0, dp(14), dp(14));
            label.setCompoundDrawablesRelative(heart, null, null, null);
            label.setCompoundDrawablePadding(dp(5));
        }
        return label;
    }

    /** What was written with the likes. It scrolls if it would leave too little space to the profile. */
    private View messages(List<HistoryStore.Message> messages) {
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(4), dp(16), dp(4));
        for (HistoryStore.Message message : messages) {
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            size.bottomMargin = dp(8);
            list.addView(message(message), size);
        }
        int maximum = activity.getResources().getDisplayMetrics().heightPixels / 3;
        ScrollView scroll = new ScrollView(activity) {
            @Override
            protected void onMeasure(int width, int height) {
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(maximum, MeasureSpec.AT_MOST));
            }
        };
        scroll.addView(list);
        return scroll;
    }

    private View message(HistoryStore.Message message) {
        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = text(strings.message, 12);
        title.setTextColor(SECONDARY);
        title.setTypeface(labelFont);
        texts.addView(title);
        texts.addView(text(message.text, 16));
        // What it answers
        for (String about : new String[]{message.question, message.answer}) {
            if (about == null || about.trim().isEmpty()) continue;
            TextView view = text(about, 13);
            view.setTextColor(SECONDARY);
            view.setMaxLines(2);
            view.setEllipsize(TextUtils.TruncateAt.END);
            view.setPadding(0, dp(4), 0, 0);
            texts.addView(view);
        }

        LinearLayout box = new LinearLayout(activity);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.setBackground(Shapes.rounded(PLACEHOLDER, dp(RADIUS)));
        box.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (message.photo != null && !message.photo.isEmpty()) {
            ImageView photo = new ImageView(activity);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photo.setBackground(Shapes.rounded(BACKGROUND, dp(RADIUS)));
            photo.setClipToOutline(true);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(56), dp(56));
            size.setMarginStart(dp(12));
            box.addView(photo, size);
            PhotoLoader.load(photo, message.photo, dp(56));
        }
        return box;
    }

    private View photos(HistoryStore.Entry entry) {
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        TextView notice = text(strings.photosOnly, 14);
        notice.setTextColor(SECONDARY);
        notice.setPadding(0, 0, 0, dp(16));
        list.setPadding(dp(16), dp(4), dp(16), dp(16));
        list.addView(notice);

        int width = activity.getResources().getDisplayMetrics().widthPixels - dp(32);
        int number = 0;
        for (String url : entry.photos) {
            ImageView photo = new ImageView(activity);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photo.setBackground(Shapes.rounded(PLACEHOLDER, dp(RADIUS)));
            photo.setClipToOutline(true);
            LinearLayout.LayoutParams size =
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, width);
            size.bottomMargin = dp(12);
            FrameLayout frame = new FrameLayout(activity);
            frame.addView(photo);
            if (HingeBridge.isDownloadEnabled()) frame.addView(downloadButton(url, entry.name, ++number), corner());
            list.addView(frame, size);
            PhotoLoader.load(photo, url, width);
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(list);
        return scroll;
    }

    /** As the one that the patch adds to the photos that Hinge draws. */
    private View downloadButton(String url, String name, int number) {
        ImageView button = new ImageView(activity);
        button.setImageDrawable(Shapes.download(TEXT));
        button.setPadding(dp(12), dp(12), dp(12), dp(12));
        button.setBackground(Shapes.rounded(Color.WHITE, dp(24)));
        button.setContentDescription(strings.download);
        button.setOnClickListener(view -> HistoryPatch.download(url, false, name, number));
        return button;
    }

    private FrameLayout.LayoutParams corner() {
        FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM | Gravity.END);
        size.setMargins(0, 0, 0, dp(10));
        size.setMarginEnd(dp(10));
        return size;
    }
}
