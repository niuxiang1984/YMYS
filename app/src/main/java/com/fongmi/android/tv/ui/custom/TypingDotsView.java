package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.SweepGradient;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

/**
 * 全局加载指示：YMBox 的炫彩花瓣团块（原实现是 Compose Canvas）。
 *
 * <p>形状是极坐标花瓣团块 r = R * (1 + a * cos4θ + b * cos8θ)，随时间旋转并在"四叶"与
 * "八叶偏圆"之间呼吸变形；填充是环形彩虹渐变，渐变角度持续旋转，所以颜色沿轮廓流动。
 */
public class TypingDotsView extends View {

    private static final float TWO_PI = 6.2831855f;
    private static final long SPIN_MS = 7200L;
    private static final long HUE_MS = 3600L;
    private static final long BREATH_MS = 1700L;
    private static final long MORPH_MS = 4200L;
    private static final float EIGHT_LOBE_AMPLITUDE = 0.115f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Matrix matrix = new Matrix();
    private SweepGradient shader;
    private float shaderCenterX = Float.NaN;
    private float shaderCenterY = Float.NaN;
    private long startAt;
    private boolean running;

    public TypingDotsView(Context context) {
        this(context, null);
    }

    public TypingDotsView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public TypingDotsView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        paint.setStyle(Paint.Style.FILL);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int size = (int) (48f * getResources().getDisplayMetrics().density);
        int width = resolveSize(size, widthMeasureSpec);
        int height = resolveSize(size, heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        start();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) start();
        else stop();
    }

    private void start() {
        if (running) return;
        running = true;
        startAt = SystemClock.uptimeMillis();
        postInvalidateOnAnimation();
    }

    private void stop() {
        running = false;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!running) return;
        long now = SystemClock.uptimeMillis() - startAt;

        float spin = (now % SPIN_MS) / (float) SPIN_MS * TWO_PI;
        float hueDegrees = (now % HUE_MS) / (float) HUE_MS * 360f;
        float breath = 0.20f + 0.14f * (float) (0.5 - 0.5 * Math.cos(TWO_PI * (now % BREATH_MS) / BREATH_MS));
        float morph = (float) (0.5 - 0.5 * Math.cos(TWO_PI * (now % MORPH_MS) / MORPH_MS));

        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float baseRadius = Math.min(getWidth(), getHeight()) / 2f * 0.80f * (1f + 0.03f * morph);

        if (shader == null || shaderCenterX != cx || shaderCenterY != cy) {
            shader = new SweepGradient(cx, cy, GRADIENT_COLORS, null);
            shaderCenterX = cx;
            shaderCenterY = cy;
        }
        matrix.setRotate(hueDegrees, cx, cy);
        shader.setLocalMatrix(matrix);

        path.reset();
        int steps = (int) Math.max(192f, Math.min(1024f, Math.min(getWidth(), getHeight()) * 1.25f));
        for (int s = 0; s <= steps; s++) {
            float angle = s / (float) steps * TWO_PI;
            float lobe = angle - spin;
            float radius = baseRadius * (1f
                    + (1f - morph) * breath * (float) Math.cos(4f * lobe)
                    + (0.05f * (1f - morph) + EIGHT_LOBE_AMPLITUDE * morph) * (float) Math.cos(8f * lobe));
            float x = cx + radius * (float) Math.cos(angle);
            float y = cy + radius * (float) Math.sin(angle);
            if (s == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        path.close();

        paint.setShader(shader);
        paint.setAlpha(255);
        paint.setDither(true);
        canvas.drawPath(path, paint);
        postInvalidateOnAnimation();
    }

    /** 首尾同色，相邻色标之间插值，得到 65 段平滑彩虹（与 YMBox 一致）。 */
    private static final int[] GRADIENT_COLORS = buildGradient();

    private static int[] buildGradient() {
        int[] base = {
                0xFF2F6BFF, 0xFF00C2FF, 0xFF21D07A, 0xFFB8E63C, 0xFFFFD23F,
                0xFFFF7A3D, 0xFFFF3D6E, 0xFFB44DFF, 0xFF2F6BFF
        };
        int divisions = 8;
        int[] out = new int[(base.length - 1) * divisions + 1];
        int index = 0;
        for (int i = 0; i < base.length - 1; i++) {
            int from = base[i];
            int to = base[i + 1];
            for (int k = 0; k < divisions; k++) {
                float t = k / (float) divisions;
                int a = (from >>> 24) & 0xFF;
                int r = ((from >> 16 & 0xFF) + (int) (((to >> 16 & 0xFF) - (from >> 16 & 0xFF)) * t));
                int g = ((from >> 8 & 0xFF) + (int) (((to >> 8 & 0xFF) - (from >> 8 & 0xFF)) * t));
                int b = ((from & 0xFF) + (int) (((to & 0xFF) - (from & 0xFF)) * t));
                out[index++] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }
        out[index] = base[base.length - 1];
        return out;
    }

}

