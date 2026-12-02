package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.TransitionDrawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.target.Target;
import com.bumptech.glide.request.transition.Transition;
import com.fongmi.android.tv.utils.ResUtil;

/**
 * 首页 V2 的 hero 大图容器。
 *
 * <p>原件里它负责把整屏剧照铺满并按窗口比例居中裁切。这里保持同一套语义：外部只给 Bitmap，
 * 视图自己做 scaleType=CENTER_CROP 的绘制，换图时走一次淡入，避免切剧时整屏硬闪。
 */
public class HeroImageView extends AppCompatImageView {

    private static final long FADE_MS = 260L;

    private String loadedUrl;
    private String displayedUrl;
    private Bitmap currentBitmap;
    private Bitmap underlayBitmap;
    private boolean lastUnfit;
    private CustomTarget<Drawable> target;
    private Runnable pendingReady;
    private Runnable pendingUnfit;

    public HeroImageView(Context context) {
        this(context, null);
    }

    public HeroImageView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public HeroImageView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setScaleType(ImageView.ScaleType.CENTER_CROP);
    }

    /**
     * 换 hero 底图。传 null 时直接清空，不做动画。
     *
     * <p>有旧图时走双层交叉淡入（旧图垫底、新图叠上淡入），切剧时画面不会先回到底色再亮起来
     * ——261124 的 HeroImageView 也是这个行为。
     *
     * <p>注意：这里一定先 copy 一份自有位图再交给 TransitionDrawable。Glide 在 clear target 时
     * 会回收它那层的 Bitmap，如果直接把 Glide 的 bitmap 塞进 TransitionDrawable，快速换卡时
     * 就会在 draw 阶段撞上 "Canvas: trying to use a recycled bitmap"（首页/历史页都崩过）。
     */
    public void setHeroBitmap(@Nullable Bitmap bitmap) {
        if (bitmap == null) {
            animate().cancel();
            setAlpha(1f);
            setImageDrawable(null);
            currentBitmap = null;
            underlayBitmap = null;
            return;
        }
        Bitmap next = copyOf(bitmap);
        if (next == null) return;
        Bitmap previous = currentBitmap;
        animate().cancel();
        setAlpha(1f);
        if (previous == null || previous.isRecycled() || previous == next) {
            setImageBitmap(next);
            currentBitmap = next;
            underlayBitmap = null;
            return;
        }
        Drawable[] layers = new Drawable[]{
                new BitmapDrawable(getResources(), previous),
                new BitmapDrawable(getResources(), next)};
        TransitionDrawable crossFade = new TransitionDrawable(layers);
        crossFade.setCrossFadeEnabled(true);
        setImageDrawable(crossFade);
        crossFade.startTransition((int) FADE_MS);
        currentBitmap = next;
        underlayBitmap = previous;
        final Bitmap settled = next;
        postDelayed(() -> {
            if (currentBitmap == settled) {
                setImageBitmap(settled);
                underlayBitmap = null;
            }
        }, FADE_MS + 40);
    }

    /** 自持一份位图，避免 Glide 回收导致 TransitionDrawable 画到已回收的位图。 */
    @Nullable
    private Bitmap copyOf(@Nullable Bitmap source) {
        if (source == null) return null;
        try {
            if (source.isRecycled() || source.getWidth() <= 0 || source.getHeight() <= 0) return null;
            return source.copy(Bitmap.Config.ARGB_8888, false);
        } catch (Throwable e) {
            return null;
        }
    }

    /** 当前是否已经铺着某张（未被判为竖版）的剧照。 */
    public boolean hasArtwork() {
        return currentBitmap != null;
    }

    /** 当前铺着的剧照是不是这一张。 */
    public boolean isShowing(String url) {
        return !TextUtils.isEmpty(url) && TextUtils.equals(url, displayedUrl);
    }

    /**
     * 按 URL 载入整屏尺寸的 hero 图；同一张图不重复加载，换图沿用淡入。
     */
    public void loadArtwork(String url) {
        loadArtwork(url, null);
    }

    public void loadArtwork(String url, @Nullable Runnable onUnfit) {
        loadArtwork(url, null, onUnfit);
    }

    /**
     * 带"已铺好"回调的版本：图真正铺上去之后回调上层把占位的小卡片收掉；
     * 加载失败或图片明显不是横版剧照时走 onUnfit，让上层继续用原始背景 + 小卡片。
     */
    public void loadArtwork(String url, @Nullable Runnable onReady, @Nullable Runnable onUnfit) {
        if (TextUtils.isEmpty(url)) {
            loadedUrl = null;
            displayedUrl = null;
            lastUnfit = false;
            pendingReady = null;
            pendingUnfit = null;
            clearTarget();
            setHeroBitmap(null);
            return;
        }
        pendingReady = onReady;
        pendingUnfit = onUnfit;
        if (TextUtils.equals(url, loadedUrl)) {
            // 同一张图：已经在屏上就直接回调，还在路上就等当前请求回来
            if (!TextUtils.isEmpty(displayedUrl) && TextUtils.equals(url, displayedUrl)) {
                run(pendingReady);
            } else if (lastUnfit) {
                run(pendingUnfit);
            }
            return;
        }
        loadedUrl = url;
        lastUnfit = false;
        clearTarget();
        target = new CustomTarget<Drawable>() {
            @Override
            public void onResourceReady(@NonNull Drawable resource, @Nullable Transition<? super Drawable> transition) {
                if (!TextUtils.equals(loadedUrl, url)) return;
                if (resource instanceof BitmapDrawable) {
                    Bitmap bitmap = ((BitmapDrawable) resource).getBitmap();
                    boolean unfit = bitmap.getWidth() > 0 && bitmap.getHeight() > 0
                            && bitmap.getWidth() / (float) bitmap.getHeight() < 1.5f;
                    lastUnfit = unfit;
                    if (unfit) {
                        // 竖版海报不能当整屏剧照：不铺，交给上层继续用竖海报兜底
                        run(pendingUnfit);
                        return;
                    }
                    setHeroBitmap(bitmap);
                    displayedUrl = url;
                    run(pendingReady);
                } else {
                    lastUnfit = false;
                    setAlpha(1f);
                    setImageDrawable(resource);
                    displayedUrl = url;
                    run(pendingReady);
                }
            }

            @Override
            public void onLoadCleared(@Nullable Drawable placeholder) {
            }
        };
        try {
            Glide.with(this).load(url)
                    .override(ResUtil.getScreenWidth(), ResUtil.getScreenHeight())
                    .centerCrop()
                    .listener(new RequestListener<Drawable>() {
                        @Override
                        public boolean onLoadFailed(@Nullable GlideException e, Object model, Target<Drawable> target1, boolean isFirstResource) {
                            if (!TextUtils.equals(loadedUrl, url)) return false;
                            lastUnfit = true;
                            run(pendingUnfit);
                            return false;
                        }

                        @Override
                        public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target1, DataSource dataSource, boolean isFirstResource) {
                            return false;
                        }
                    })
                    .into(target);
        } catch (Throwable ignored) {
        }
    }

    private static void run(@Nullable Runnable runnable) {
        if (runnable != null) runnable.run();
    }

    private void clearTarget() {
        if (target == null) return;
        try {
            Glide.with(this).clear(target);
        } catch (Throwable ignored) {
        }
        target = null;
    }

    @Override
    protected void onDetachedFromWindow() {
        clearTarget();
        super.onDetachedFromWindow();
    }

    /**
     * 外层按比例算出的稳定高度（原件是 fill_parent，这里保留接口给将来做"上下留白"用）。
     */
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        ViewGroup.LayoutParams params = getLayoutParams();
        if (params != null && params.height == ViewGroup.LayoutParams.MATCH_PARENT) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
