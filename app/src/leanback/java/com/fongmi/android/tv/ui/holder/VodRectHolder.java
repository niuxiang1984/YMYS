package com.fongmi.android.tv.ui.holder;

import android.view.animation.DecelerateInterpolator;

import androidx.annotation.NonNull;

import com.bumptech.glide.Glide;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.AdapterVodRectBinding;
import com.fongmi.android.tv.ui.base.BaseVodHolder;
import com.fongmi.android.tv.ui.presenter.VodPresenter;
import com.fongmi.android.tv.utils.ImgUtil;

public class VodRectHolder extends BaseVodHolder {

    private static final float FOCUS_SCALE = 1.06f;

    private final VodPresenter.OnClickListener listener;
    private final AdapterVodRectBinding binding;
    private boolean plain;

    public VodRectHolder(@NonNull AdapterVodRectBinding binding, VodPresenter.OnClickListener listener) {
        super(binding.getRoot());
        this.binding = binding;
        this.listener = listener;
    }

    public VodRectHolder size(int[] size) {
        binding.thumb.getLayoutParams().height = size[1];
        binding.getRoot().getLayoutParams().width = size[0];
        return this;
    }

    /** 首页 V2 形态：只有海报 + 图下名称，不显示年份/站点/备注角标。 */
    public VodRectHolder plain(boolean plain) {
        this.plain = plain;
        return this;
    }

    @Override
    public void initView(Vod item) {
        binding.name.setText(item.getName());
        binding.year.setText(item.getYear());
        binding.site.setText(item.getSiteName());
        binding.remark.setText(item.getRemarks());
        int badge = plain ? android.view.View.GONE : 0;
        binding.site.setVisibility(badge != 0 ? badge : item.getSiteVisible());
        binding.year.setVisibility(badge != 0 ? badge : item.getYearVisible());
        binding.remark.setVisibility(badge != 0 ? badge : item.getRemarkVisible());
        binding.name.setVisibility(item.getNameVisible());
        binding.getRoot().setOnClickListener(v -> listener.onItemClick(item));
        binding.getRoot().setOnLongClickListener(v -> listener.onLongClick(item));
        // 海报一律铺满卡片（centerCrop），不留黑边
        ImgUtil.load(item.getName(), item.getPic(), binding.image, true);
        // 聚焦时卡片轻微放大，271124 的手感
        if (plain) {
            float scale = binding.getRoot().isFocused() ? FOCUS_SCALE : 1f;
            binding.thumb.setScaleX(scale);
            binding.thumb.setScaleY(scale);
            binding.getRoot().setOnFocusChangeListener((v, hasFocus) -> binding.thumb.animate()
                    .scaleX(hasFocus ? FOCUS_SCALE : 1f)
                    .scaleY(hasFocus ? FOCUS_SCALE : 1f)
                    .setDuration(hasFocus ? 180 : 140)
                    .setInterpolator(new DecelerateInterpolator())
                    .start());
        } else {
            binding.getRoot().setOnFocusChangeListener(null);
            binding.thumb.setScaleX(1f);
            binding.thumb.setScaleY(1f);
        }
    }

    @Override
    public void unbind() {
        Glide.with(binding.image).clear(binding.image);
    }
}
