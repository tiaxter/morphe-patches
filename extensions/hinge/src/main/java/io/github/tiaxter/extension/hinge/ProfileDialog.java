package io.github.tiaxter.extension.hinge;

import android.app.Activity;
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
        setUp(entry.name, strings.like(entry.liked), composeView == null ? photos(entry) : composeView);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (composeView != null) HingeBridge.disposeComposeView(composeView);
    }

    private View photos(HistoryStore.Entry entry) {
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        TextView notice = text(strings.photosOnly, 14);
        notice.setPadding(dp(16), dp(8), dp(16), dp(16));
        list.addView(notice);

        int width = activity.getResources().getDisplayMetrics().widthPixels;
        for (String url : entry.photos) {
            ImageView photo = new ImageView(activity);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photo.setBackgroundColor(placeholderColor);
            LinearLayout.LayoutParams size =
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, width);
            size.bottomMargin = dp(8);
            list.addView(photo, size);
            PhotoLoader.load(photo, url, width);
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(list);
        return scroll;
    }
}
