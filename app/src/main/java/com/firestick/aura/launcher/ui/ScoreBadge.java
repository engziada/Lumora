package com.firestick.aura.launcher.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.ReplacementSpan;
import android.widget.TextView;

import androidx.annotation.NonNull;

/**
 * A TMDB score such as 8.4, drawn as a small gold tag with a star inside a line of text. It sits
 * beside {@link RatingBadge} but is filled rather than outlined, so the age rating and the score
 * are told apart at a glance from across the room.
 */
public final class ScoreBadge extends ReplacementSpan {
    private static final float TEXT_SCALE = 0.74f;
    /** The star reads as part of the tag, not as text the viewer has to decode. */
    private static final String STAR = "\u2605 ";
    private static final int FILL = 0xFFF2C14E;
    private static final int INK = 0xFF17181C;

    private final float density;
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();

    private ScoreBadge(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        fill.setColor(FILL);
        fill.setStyle(Paint.Style.FILL);
    }

    /** The text followed by the score as a tag; the text alone when there is no score. */
    public static CharSequence append(Context context, CharSequence base, String score) {
        String value = score == null ? "" : score.trim();
        if (value.isEmpty()) return base;
        SpannableStringBuilder line = new SpannableStringBuilder(base == null ? "" : base);
        if (line.length() > 0) line.append("  ");
        int start = line.length();
        line.append(STAR).append(value);
        line.setSpan(new ScoreBadge(context), start, line.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return line;
    }

    /**
     * Like {@link #append} for a single-line view: the text is shortened with an ellipsis so the
     * tag is not cut off. Before the view is laid out, the text stays whole.
     */
    public static CharSequence fit(TextView view, CharSequence base, String score) {
        CharSequence full = append(view.getContext(), base, score);
        int width = view.getWidth() - view.getTotalPaddingLeft() - view.getTotalPaddingRight();
        TextPaint paint = view.getPaint();
        if (full == base || width <= 0 || Layout.getDesiredWidth(full, paint) <= width) return full;
        float tag = Layout.getDesiredWidth(append(view.getContext(), "x", score), paint) - paint.measureText("x");
        CharSequence shorter = TextUtils.ellipsize(base, paint, Math.max(0f, width - tag), TextUtils.TruncateAt.END);
        return append(view.getContext(), shorter, score);
    }

    private void prepare(Paint paint) {
        text.set(paint);
        text.setTextSize(paint.getTextSize() * TEXT_SCALE);
        text.setFakeBoldText(true);
        text.setColor(INK);
    }

    @Override
    public int getSize(@NonNull Paint paint, CharSequence line, int start, int end, Paint.FontMetricsInt metrics) {
        prepare(paint);
        if (metrics != null) paint.getFontMetricsInt(metrics);
        return Math.round(text.measureText(line, start, end) + 14f * density);
    }

    @Override
    public void draw(@NonNull Canvas canvas, CharSequence line, int start, int end, float x, int top, int y, int bottom,
                     @NonNull Paint paint) {
        prepare(paint);
        float width = text.measureText(line, start, end);
        Paint.FontMetrics own = text.getFontMetrics(), host = paint.getFontMetrics();
        float baseline = y + (host.ascent + host.descent) / 2f - (own.ascent + own.descent) / 2f;
        float pad = 3f * density;
        box.set(x, baseline + own.ascent - pad, x + width + 2f * pad, baseline + own.descent + pad);
        float radius = box.height() / 2.4f;
        canvas.drawRoundRect(box, radius, radius, fill);
        canvas.drawText(line, start, end, x + pad, baseline, text);
    }
}
