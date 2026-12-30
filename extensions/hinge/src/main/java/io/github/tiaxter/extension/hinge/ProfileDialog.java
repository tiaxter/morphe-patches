package io.github.tiaxter.extension.hinge;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A profile of the history: it can only be read. */
final class ProfileDialog extends FullScreenDialog {

    private final View composeView;

    /** {@code profile} is null if only the name and the photos are available. */
    ProfileDialog(Activity activity, HistoryStore.Entry entry, Object profile) {
        super(activity);
        composeView = profile == null ? null : HingeBridge.createComposeView(
                activity, HingeBridge.createComposable(new Lambdas.ProfileContent(profile), 0x74696179));
        View download = !HingeBridge.isDownloadEnabled() || entry.photos.isEmpty() ? null : button(
                Shapes.download(TEXT), strings.downloadPhotos,
                view -> new PhotosDialog(activity, entry.name, entry.photos).show());
        setUp(entry.name, likeLabel(entry.liked), download, composeView == null ? photos(entry) : composeView);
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

    private View photos(HistoryStore.Entry entry) {
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        TextView notice = text(strings.photosOnly, 14);
        notice.setTextColor(SECONDARY);
        notice.setPadding(0, 0, 0, dp(16));
        list.setPadding(dp(16), dp(4), dp(16), dp(16));
        list.addView(notice);

        int width = activity.getResources().getDisplayMetrics().widthPixels - dp(32);
        for (String url : entry.photos) {
            ImageView photo = new ImageView(activity);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photo.setBackground(Shapes.rounded(PLACEHOLDER, dp(RADIUS)));
            photo.setClipToOutline(true);
            LinearLayout.LayoutParams size =
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, width);
            size.bottomMargin = dp(12);
            list.addView(photo, size);
            PhotoLoader.load(photo, url, width);
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(list);
        return scroll;
    }
}
