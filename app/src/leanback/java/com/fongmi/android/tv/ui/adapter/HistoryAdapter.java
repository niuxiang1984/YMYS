package com.fongmi.android.tv.ui.adapter;

import android.text.TextUtils;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.databinding.AdapterHistoryPosterBinding;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.TmdbManualMatch;

/**
 * 历史页单行卡片适配器（对齐 5.5.6-261124 的 adapter_history_poster）。
 *
 * <p>与 261124 一致：卡片写死 120×180、只有一个单行卡名、左上站点标、右上 TMDB 角标；
 * 卡内不再显示"已看时长"和进度条（进度信息统一放在页面 hero 区的进度组里）。
 */
public class HistoryAdapter extends BaseDiffAdapter<History, HistoryAdapter.ViewHolder> {

    /** 与首页/搜索页统一的焦点动画：1.08 倍、120ms 进 / 150ms 出、抬升 5f。 */
    private static final float FOCUS_SCALE = 1.08f;
    private static final int FOCUS_IN_MS = 120;
    private static final int FOCUS_OUT_MS = 150;
    private static final float FOCUS_Z = 5f;

    private final OnClickListener listener;
    private boolean delete;

    public HistoryAdapter(OnClickListener listener) {
        this.listener = listener;
    }

    /** 聚焦红框直接吃 View 的 focused 状态，不再靠数据重建标记"当前这一条"。 */

    public interface OnClickListener {

        void onItemClick(History item);

        void onItemDelete(History item, int position);

        boolean onLongClick();

        /** 焦点落到某张卡上：驱动 hero 区换成这张卡对应的剧。 */
        void onItemFocus(History item, int position);
    }

    public boolean isDelete() {
        return delete;
    }

    public void setDelete(boolean delete) {
        this.delete = delete;
        notifyItemRangeChanged(0, getItemCount());
    }

    @Override
    public void clear() {
        super.clear();
        setDelete(false);
        History.deleteForDisplay();
    }

    private void setClickListener(ViewHolder holder, History item) {
        View root = holder.itemView;
        root.setOnLongClickListener(view -> listener.onLongClick());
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
        History item = getItem(position);
        setClickListener(holder, item);
        holder.binding.name.setText(item.getVodName());
        holder.binding.site.setText(item.getSiteName());
        holder.binding.site.setVisibility(item.getSiteVisible());
        // 261124：手动匹配过的条目按 TMDB 那张竖海报画，右上角亮 TMDB 小字
        TmdbItem manual = TmdbManualMatch.find(item.getSiteKey(), item.getVodId(), item.getVodName());
        String tmdbPoster = TmdbManualMatch.posterOf(manual);
        boolean matched = item.getTmdbId() > 0 || manual != null;
        holder.binding.tmdbTag.setVisibility(matched ? View.VISIBLE : View.GONE);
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

        /**
         * 只放大海报区（焦框也只包海报），卡名尺寸和位置恒定。
         * pivot 取海报底边：向上生长，卡名不会被整体缩放推到屏幕下沿。
         */
        private void animateFocus(boolean focused) {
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
