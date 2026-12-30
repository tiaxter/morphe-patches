package io.github.tiaxter.extension.hinge;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;

/** The icons and backgrounds, in code because the patch adds no resources to Hinge. */
final class Shapes {

    // The paths are drawn in a square of this size
    private static final float VIEWPORT = 24;

    private Shapes() {
    }

    static Drawable heart(int color) {
        Path path = new Path();
        path.moveTo(12, 21.35f);
        path.lineTo(10.55f, 20.03f);
        path.cubicTo(5.4f, 15.36f, 2, 12.28f, 2, 8.5f);
        path.cubicTo(2, 5.42f, 4.42f, 3, 7.5f, 3);
        path.cubicTo(9.24f, 3, 10.91f, 3.81f, 12, 5.09f);
        path.cubicTo(13.09f, 3.81f, 14.76f, 3, 16.5f, 3);
        path.cubicTo(19.58f, 3, 22, 5.42f, 22, 8.5f);
        path.cubicTo(22, 12.28f, 18.6f, 15.36f, 13.45f, 20.04f);
        path.close();
        return new Icon(path, color, false);
    }

    static Drawable back(int color) {
        Path path = new Path();
        path.moveTo(15, 5);
        path.lineTo(8, 12);
        path.lineTo(15, 19);
        return new Icon(path, color, true);
    }

    /** An arrow that points down. */
    static Drawable download(int color) {
        Path path = new Path();
        path.moveTo(12, 5);
        path.lineTo(12, 19);
        path.moveTo(6, 13);
        path.lineTo(12, 19);
        path.lineTo(18, 13);
        return new Icon(path, color, true);
    }

    /** An arrow that points down to a tray. */
    static Drawable backup(int color) {
        Path path = new Path();
        path.moveTo(12, 4);
        path.lineTo(12, 15);
        path.moveTo(7, 10);
        path.lineTo(12, 15);
        path.lineTo(17, 10);
        path.moveTo(4, 15);
        path.lineTo(4, 20);
        path.lineTo(20, 20);
        path.lineTo(20, 15);
        return new Icon(path, color, true);
    }

    static GradientDrawable rounded(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(radius);
        return shape;
    }

    /** Darkens the bottom of a photo, so that white text can be read on it. */
    static Drawable scrim() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x00000000, 0xB3000000});
    }

    private static final class Icon extends Drawable {
        private final Path path;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Icon(Path path, int color, boolean stroke) {
            this.path = path;
            paint.setColor(color);
            if (stroke) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
            }
        }

        @Override
        public void draw(Canvas canvas) {
            int saved = canvas.save();
            canvas.translate(getBounds().left, getBounds().top);
            canvas.scale(getBounds().width() / VIEWPORT, getBounds().height() / VIEWPORT);
            canvas.drawPath(path, paint);
            canvas.restoreToCount(saved);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            paint.setColorFilter(filter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
