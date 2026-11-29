package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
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
    private boolean lastUnfit;
    private CustomTarget<Drawable> target;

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
     * 换 hero 底图并淡入。传 null 时直接清空，不做动画。
     */
    public void setHeroBitmap(@Nullable Bitmap bitmap) {
        if (bitmap == null) {
            animate().cancel();
            setAlpha(1f);
            setImageDrawable(null);
            return;
        }
        animate().cancel();
        setAlpha(0f);
        setImageBitmap(bitmap);
        animate().alpha(1f).setDuration(FADE_MS).start();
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
            lastUnfit = false;
            clearTarget();
            setHeroBitmap(null);
            return;
        }
        if (TextUtils.equals(url, loadedUrl)) {
            if (lastUnfit) {
                if (onUnfit != null) onUnfit.run();
            } else if (onReady != null) {
                onReady.run();
            }
            return;
        }
        loadedUrl = url;
        lastUnfit = false;
        clearTarget();
        target = new CustomTarget<Drawable>() {
            @Override
            public void onResourceReady(@NonNull Drawable resource, @Nullable Transition<? super Drawable> transition) {
                if (resource instanceof BitmapDrawable) {
                    Bitmap bitmap = ((BitmapDrawable) resource).getBitmap();
                    setHeroBitmap(bitmap);
                    lastUnfit = bitmap.getWidth() > 0 && bitmap.getHeight() > 0
                            && bitmap.getWidth() / (float) bitmap.getHeight() < 1.5f;
                    if (lastUnfit) {
                        if (onUnfit != null) onUnfit.run();
                    } else if (onReady != null) {
                        onReady.run();
                    }
                } else {
                    setAlpha(0f);
                    setImageDrawable(resource);
                    animate().alpha(1f).setDuration(FADE_MS).start();
                    if (onReady != null) onReady.run();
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
                            lastUnfit = true;
                            if (onUnfit != null) onUnfit.run();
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
