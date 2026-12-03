package com.fongmi.android.tv.ui.custom;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.fongmi.android.tv.utils.ResUtil;

/**
 * 追剧日历节点圆点（对标 5.5.6-261124 的 {@code eq3}）。
 *
 * <p>四态：常态空心白圈 / 选中未聚焦的红色空心环 / 聚焦的实心红点 / 无排期的空心圈加斜杠。
 * 尺寸不再写死在 drawable 里，由外部给 bounds（这里按 11dp 画）。
 */
public class KeepDotDrawable extends Drawable {

    public static final int IDLE = 0;
    public static final int SELECTED = 1;
    public static final int FOCUSED = 2;
    public static final int DISABLED = 3;

    private static final int COLOR_RED = 0xFFF04438;
    private static final int COLOR_RED_DEEP = 0xFFC7302A;
    private static final int COLOR_IDLE = 0x52FFFFFF;
    /** 红点 / 红线的同一个色：现在整条白（要换回红，把这里和 KeepAxisLayout 的 COLOR_ACTIVE 一起改成 0xFFF04438）。 */
    private static final int COLOR_ACTIVE = 0xFFFFFFFF;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int state = IDLE;

    public KeepDotDrawable() {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, ResUtil.dp2px(1)));
    }

    public void setState(int value) {
        if (this.state == value) return;
        this.state = value;
        invalidateSelf();
    }

    public int getDotState() {
        return state;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        float radius = Math.min(bounds.width(), bounds.height()) / 2f;
        float cx = bounds.centerX();
        float cy = bounds.centerY();
        paint.setShader(null);
        if (state == FOCUSED) {
            // 实心点 + 外圈光晕：核心不透明，外侧一圈径向淡出，看着像自己发光
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(cx, cy, radius,
                    new int[]{COLOR_ACTIVE, COLOR_ACTIVE, 0x00FFFFFF},
                    new float[]{0f, 0.78f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, radius, paint);
            paint.setShader(null);
        } else if (state == SELECTED) {
            // 选中未聚焦：同色实心环，不再半透明
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, ResUtil.dp2px(2)));
            paint.setColor(COLOR_ACTIVE);
            canvas.drawCircle(cx, cy, radius - ResUtil.dp2px(1), paint);
        } else {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, ResUtil.dp2px(1)));
            paint.setColor(COLOR_IDLE);
            canvas.drawCircle(cx, cy, radius - paint.getStrokeWidth() / 2f, paint);
            if (state == DISABLED) {
                paint.setColor(0x80FFFFFF);
                float offset = radius * 0.7f;
                canvas.drawLine(cx - offset, cy + offset, cx + offset, cy - offset, paint);
            }
        }
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
