package com.fongmi.android.tv.ui.adapter;

import android.text.TextUtils;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.databinding.AdapterHistoryPosterBinding;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.TmdbManualMatch;

/**
 * 收藏/追剧页单行卡片适配器（对齐 5.5.6-261124 的 adapter_keep_poster）。
 *
 * <p>与 261124 一致：120×180 竖海报 + 单行卡名 + 左上站点标；焦点卡驱动 hero 换成这部剧。
 */
public class KeepAdapter extends BaseDiffAdapter<Keep, KeepAdapter.ViewHolder> {

    private static final float FOCUS_SCALE = 1.08f;
    private static final int FOCUS_IN_MS = 120;
    private static final int FOCUS_OUT_MS = 150;
    private static final float FOCUS_Z = 5f;

    private final OnClickListener listener;
    private boolean delete;

    public KeepAdapter(OnClickListener listener) {
        this.listener = listener;
    }

    public interface OnClickListener {

        void onItemClick(Keep item);

        void onItemDelete(Keep item, int position);

        /** 长按卡片：和首页一样弹换源搜索弹窗（261124 的 quick search）。 */
        boolean onLongClick(Keep item);

        /** 焦点落到某张卡上：驱动 hero 换成这部剧。 */
        void onItemFocus(Keep item, int position);
    }

    public boolean isDelete() {
        return delete;
    }

    public void setDelete(boolean delete) {
        this.delete = delete;
        notifyItemRangeChanged(0, getItemCount());
    }

    private void setClickListener(ViewHolder holder, Keep item) {
        View root = holder.itemView;
        root.setOnLongClickListener(view -> listener.onLongClick(item));
        root.setOnClickListener(view -> {
            if (isDelete()) listener.onItemDelete(item, holder.getBindingAdapterPosition());
            else listener.onItemClick(item);
        });
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterHistoryPosterBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Keep item = getItem(position);
        setClickListener(holder, item);
        holder.binding.name.setText(item.getVodName());
        holder.binding.site.setText(item.getSiteName());
        holder.binding.site.setVisibility(View.VISIBLE);
        // 261124：手动匹配过的条目，卡片图纸换成 TMDB 那张竖海报，右上角亮 TMDB 小字
        TmdbItem manual = TmdbManualMatch.find(item.getSiteKey(), item.getVodId(), item.getVodName());
        String tmdbPoster = TmdbManualMatch.posterOf(manual);
        holder.binding.tmdbTag.setVisibility(manual == null ? View.GONE : View.VISIBLE);
        holder.binding.delete.setVisibility(delete ? View.VISIBLE : View.GONE);
        ImgUtil.load(item.getVodName(), TextUtils.isEmpty(tmdbPoster) ? item.getVodPic() : tmdbPoster, holder.binding.image);
        holder.setMarquee(holder.itemView.hasFocus());
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        super.onViewRecycled(holder);
        holder.setMarquee(false);
        holder.itemView.animate().cancel();
        holder.itemView.setScaleX(1f);
        holder.itemView.setScaleY(1f);
        holder.itemView.setTranslationZ(0f);
        holder.binding.imageWrapper.animate().cancel();
        holder.binding.imageWrapper.setScaleX(1f);
        holder.binding.imageWrapper.setScaleY(1f);
        Glide.with(holder.binding.image).clear(holder.binding.image);
    }

    public class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterHistoryPosterBinding binding;

        public ViewHolder(@NonNull AdapterHistoryPosterBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            setFocusListener();
        }

        private void setFocusListener() {
            itemView.setOnFocusChangeListener((v, hasFocus) -> {
                setMarquee(hasFocus);
                animateFocus(hasFocus);
                if (hasFocus) {
                    int position = getBindingAdapterPosition();
                    if (position != RecyclerView.NO_POSITION && position < getItemCount()) {
                        listener.onItemFocus(getItem(position), position);
                    }
                }
            });
        }

        private void animateFocus(boolean focused) {
            // 261124：聚焦只放大海报区（焦框也只包海报），卡名尺寸和位置恒定，
            // 否则整卡缩放会把卡名一起推到底边、贴着屏幕下沿。
            View target = binding.imageWrapper;
            if (target.getWidth() > 0 && target.getHeight() > 0) {
                target.setPivotX(target.getWidth() / 2f);
                target.setPivotY(target.getHeight());
            }
            target.animate().cancel();
            target.animate()
                    .scaleX(focused ? FOCUS_SCALE : 1f)
                    .scaleY(focused ? FOCUS_SCALE : 1f)
                    .setDuration(focused ? FOCUS_IN_MS : FOCUS_OUT_MS)
                    .start();
            target.setTranslationZ(focused ? FOCUS_Z : 0f);
        }

        private void setMarquee(boolean active) {
            binding.name.setSelected(active);
            binding.site.setSelected(active);
        }
    }
}
