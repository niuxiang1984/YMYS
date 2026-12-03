package com.fongmi.android.tv.ui.custom;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.fongmi.android.tv.utils.ResUtil;

/**
 * 追剧日历的轴线容器（对标 5.5.6-261124 的 {@code eg1}）。
 *
 * <p>底下那条贯穿全行的细线、以及当前节点处向两侧淡出的红线，都由这里自绘，节点本身只是普通的
 * TextView + 圆点；这样线不会被节点分割成一段一段，圆点周围也留得出间隙。
 *
 * <p>红线画法照搬 261124：以当前节点中心为原点，左右各 32dp 为渐变范围，
 * 颜色从透明 → 主题红 → 透明（端点 alpha=0，所以看着是"两头淡出的一小段"），
 * 切换节点时这段红线用 150ms 减速插值从旧点滑到新点。
 */
public class KeepAxisLayout extends FrameLayout {

    private static final int COLOR_TRACK = 0x26FFFFFF;
    /** 与 KeepDotDrawable 的 COLOR_ACTIVE 保持同一个值：线的中心色＝点的颜色。 */
    private static final int COLOR_ACTIVE = 0xFFFFFFFF;
    private static final long DURATION = 150L;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 外发光：比主线粗几倍、更透，压在主线下层，看着像一条亮线在发光。 */
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 线粗：261124 是 2dp，这里按用户要求比原来 1dp 的细线粗一点。 */
    private final float stroke = ResUtil.dp2px(2);
    /** 线在圆点边缘断开，间隙 = 半颗圆点 + 线粗。 */
    private final float gap = stroke + ResUtil.dp2px(13) / 2f;
    /** 红线向两侧延伸的长度（261124 的 32dp）。 */
    private final float halfSpan = ResUtil.dp2px(32);

    private LinearLayout track;
    private int index = -1;
    private ValueAnimator animator;
    private boolean animating;
    private float curX;

    public KeepAxisLayout(Context context) {
        this(context, null);
    }

    public KeepAxisLayout(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public KeepAxisLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        trackPaint.setColor(COLOR_TRACK);
        trackPaint.setStyle(Paint.Style.FILL);
        activePaint.setStyle(Paint.Style.STROKE);
        activePaint.setStrokeWidth(stroke);
        activePaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeWidth(stroke * 3.4f);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        if (getChildCount() > 0 && getChildAt(0) instanceof LinearLayout) track = (LinearLayout) getChildAt(0);
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    /** 节点整批重建时调一次，等重新布局后再落焦点。 */
    public void reset() {
        stop();
        index = -1;
        invalidate();
    }

    /** 当前红点所在节点；-1 表示不画红线。 */
    public void setFocusIndex(int value) {
        if (track == null) return;
        if (value < 0 || value >= track.getChildCount()) value = -1;
        if (value == index) {
            invalidate();
            return;
        }
        int previous = index;
        index = value;
        stop();
        if (value < 0 || previous < 0 || track.getChildAt(previous).getWidth() == 0) {
            invalidate();
            return;
        }
        final float from = center(previous);
        final float to = center(value);
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(DURATION);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(animation -> {
            animating = true;
            curX = from + (to - from) * (float) animation.getAnimatedValue();
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                animating = false;
                invalidate();
            }
        });
        animating = true;
        curX = from;
        animator.start();
    }

    private void stop() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        animating = false;
    }

    private float center(int position) {
        View child = track.getChildAt(position);
        return track.getLeft() + child.getLeft() + child.getWidth() / 2f;
    }

    /** 线穿过圆点中心：直接取第一个节点的圆点中线，圆点尺寸改了也不会错位。 */
    private float axisY() {
        if (track != null && track.getChildCount() > 0) {
            View item = track.getChildAt(0);
            if (item instanceof LinearLayout && ((LinearLayout) item).getChildCount() > 1) {
                View dot = ((LinearLayout) item).getChildAt(((LinearLayout) item).getChildCount() - 1);
                if (dot.getHeight() > 0) {
                    return track.getTop() + item.getTop() + dot.getTop() + dot.getHeight() / 2f;
                }
            }
        }
        return getHeight() - stroke;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (track == null || track.getChildCount() < 2) return;
        final int count = track.getChildCount();
        final float y = axisY();
        final float top = y - stroke / 2f;
        final float bottom = y + stroke / 2f;
        for (int i = 0; i + 1 < count; i++) {
            float x1 = center(i) + gap;
            float x2 = center(i + 1) - gap;
            if (x2 > x1) canvas.drawRect(x1, top, x2, bottom, trackPaint);
        }
        if (index < 0 || index >= count) return;
        float dot = animating ? curX : center(index);
        float start = Math.max(dot - halfSpan, center(0));
        float end = Math.min(dot + halfSpan, center(count - 1));
        if (end - start <= 1f) return;
        glowPaint.setShader(new LinearGradient(start, y, end, y,
                new int[]{0x00FFFFFF, 0x73FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        strokeActive(canvas, y, start, end, dot, glowPaint);
        glowPaint.setShader(null);
        activePaint.setShader(new LinearGradient(start, y, end, y,
                new int[]{COLOR_ACTIVE & 0xFFFFFF, COLOR_ACTIVE, COLOR_ACTIVE & 0xFFFFFF},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        strokeActive(canvas, y, start, end, dot, activePaint);
        activePaint.setShader(null);
    }

    /** 从 start 画到 end，遇到节点圆点就断开，跳过圆点周围那一段间隙。 */
    private void strokeActive(Canvas canvas, float y, float start, float end, float dot, Paint paint) {
        float cursor = start;
        for (int i = 0; i < track.getChildCount(); i++) {
            float c = center(i);
            if (Math.abs(c - dot) < gap) continue;
            float left = c - gap;
            float right = c + gap;
            if (right <= cursor) continue;
            if (left >= end) break;
            if (left > cursor) canvas.drawLine(cursor, y, Math.min(left, end), y, paint);
            cursor = Math.max(cursor, right);
        }
        if (cursor < end) canvas.drawLine(cursor, y, end, y, paint);
    }
}
