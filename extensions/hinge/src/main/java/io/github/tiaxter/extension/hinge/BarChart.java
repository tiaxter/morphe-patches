package io.github.tiaxter.extension.hinge;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import java.util.function.IntConsumer;

/** One bar for each value, from zero. A touch selects a bar. */
final class BarChart extends View {

    private static final int HEIGHT = 140;
    private static final int LABELS = 20;
    private static final int TOP = 18;

    private final int[] values;
    private final String[] labels;
    private final int maximum;
    private final IntConsumer onSelect;
    private final float density;
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint();
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int selected = -1;

    /** {@code labels} has a null where a bar has no label below it. */
    BarChart(Context context, int[] values, String[] labels, Typeface font, IntConsumer onSelect) {
        super(context);
        this.values = values;
        this.labels = labels;
        this.onSelect = onSelect;
        density = context.getResources().getDisplayMetrics().density;
        int highest = 0;
        for (int value : values) highest = Math.max(highest, value);
        maximum = highest;
        line.setColor(FullScreenDialog.PLACEHOLDER);
        line.setStrokeWidth(density);
        text.setColor(FullScreenDialog.SECONDARY);
        text.setTypeface(font);
        text.setTextSize(11 * context.getResources().getDisplayMetrics().scaledDensity);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), Math.round(HEIGHT * density));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float bottom = getHeight() - LABELS * density;
        float top = TOP * density;
        float slot = (float) getWidth() / values.length;
        float gap = Math.max(2 * density, slot * 0.25f);
        float width = Math.min(slot - gap, 28 * density);
        float radius = Math.min(4 * density, width / 2);

        // The only number is the highest value, the others show with a touch
        if (maximum > 0) {
            canvas.drawLine(0, top, getWidth(), top, line);
            text.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(String.valueOf(maximum), 0, top - 4 * density, text);
        }
        canvas.drawLine(0, bottom, getWidth(), bottom, line);

        for (int i = 0; i < values.length; i++) {
            float center = slot * (i + 0.5f);
            if (values[i] > 0) {
                float height = Math.max(2 * density, (bottom - top) * values[i] / maximum);
                float corner = Math.min(radius, height);
                bar.setColor(FullScreenDialog.ACCENT);
                bar.setAlpha(selected < 0 || selected == i ? 255 : 90);
                path.reset();
                path.addRoundRect(center - width / 2, bottom - height, center + width / 2, bottom,
                        new float[]{corner, corner, corner, corner, 0, 0, 0, 0}, Path.Direction.CW);
                canvas.drawPath(path, bar);
            }
            if (labels[i] != null) {
                // The first and the last label stay inside
                float half = text.measureText(labels[i]) / 2;
                text.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(labels[i], Math.max(half, Math.min(getWidth() - half, center)),
                        getHeight() - 4 * density, text);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                select(event.getX());
                return true;
            case MotionEvent.ACTION_UP:
                performClick();
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void select(float x) {
        int index = Math.max(0, Math.min(values.length - 1, (int) (x * values.length / getWidth())));
        if (index == selected) return;
        selected = index;
        onSelect.accept(index);
        invalidate();
    }
}
