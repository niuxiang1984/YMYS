package com.fongmi.android.tv.ui.custom;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;

/**
 * 首页 V2 的加载指示：三颗点依次亮起（原件同名类在 posterArea 中心，marginBottom 40dp）。
 */
public class TypingDotsView extends View {

    private static final int DOT_COUNT = 3;
    private static final long CYCLE_MS = 900L;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float phase;
    private ValueAnimator animator;

    public TypingDotsView(Context context) {
        this(context, null);
    }

    public TypingDotsView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public TypingDotsView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        paint.setColor(Color.WHITE);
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
        if (animator != null && animator.isRunning()) return;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(CYCLE_MS);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    private void stop() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float density = getResources().getDisplayMetrics().density;
        float radius = 4f * density;
        float gap = 10f * density;
        float total = DOT_COUNT * radius * 2 + (DOT_COUNT - 1) * gap;
        float startX = (getWidth() - total) / 2f + radius;
        float cy = getHeight() / 2f;
        for (int i = 0; i < DOT_COUNT; i++) {
            float offset = (phase + i / (float) DOT_COUNT) % 1f;
            float wave = (float) (0.35f + 0.65f * Math.abs(Math.sin(offset * Math.PI)));
            paint.setAlpha((int) (255 * wave));
            canvas.drawCircle(startX + i * (radius * 2 + gap), cy, radius, paint);
        }
    }
}
