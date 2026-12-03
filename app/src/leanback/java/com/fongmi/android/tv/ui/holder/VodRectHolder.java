package com.fongmi.android.tv.ui.holder;

import android.text.TextUtils;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.NonNull;

import com.bumptech.glide.Glide;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.AdapterVodRectBinding;
import com.fongmi.android.tv.ui.base.BaseVodHolder;
import com.fongmi.android.tv.ui.presenter.VodPresenter;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.TmdbManualMatch;

public class VodRectHolder extends BaseVodHolder {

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
        // TMDB 角标：手动选过候选 / 条目自带 tmdb 数据才亮（261124 首页卡片就是这个样子）
        com.fongmi.android.tv.bean.TmdbItem manual = TmdbManualMatch.find(item.getSiteKey(), item.getId(), item.getName());
        binding.tmdbTag.setVisibility(item.isTmdbMatched() || manual != null ? android.view.View.VISIBLE : android.view.View.GONE);
        binding.getRoot().setOnClickListener(v -> listener.onItemClick(item));
        binding.getRoot().setOnLongClickListener(v -> listener.onLongClick(item));
        // 海报一律铺满卡片（centerCrop），不留黑边；手动匹配过的条目用 TMDB 那张竖海报
        String tmdbPoster = TmdbManualMatch.posterOf(manual);
        ImgUtil.load(item.getName(), TextUtils.isEmpty(tmdbPoster) ? item.getPic() : tmdbPoster, binding.image, true);
        // 放大不在 holder 里做：leanback 的 ItemBridgeAdapter 会重设 focus 监听，
        // 统一交给 HomeV2Activity 的 selected 回调处理（selected 状态比 focus 稳）。
        binding.getRoot().setOnFocusChangeListener(null);
        binding.getRoot().setClipChildren(false);
        binding.getRoot().setScaleX(1f);
        binding.getRoot().setScaleY(1f);
        binding.thumb.setScaleX(1f);
        binding.thumb.setScaleY(1f);
    }

    @Override
    public void unbind() {
        Glide.with(binding.image).clear(binding.image);
    }
}



