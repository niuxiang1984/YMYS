package com.fongmi.android.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.databinding.AdapterHistoryPosterBinding;
import com.fongmi.android.tv.utils.ImgUtil;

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
    /** hero 区正在展示的那一条：261124 会给它加红描边，让人知道左下角那块信息是哪一部。 */
    private int current = -1;

    public HistoryAdapter(OnClickListener listener) {
        this.listener = listener;
    }

    /** 当前 hero 对应的位置；传 {@link RecyclerView#NO_POSITION} 表示没有。 */
    public void setCurrent(int position) {
        if (current == position) return;
        int old = current;
        current = position;
        if (old >= 0) notifyItemChanged(old);
        if (position >= 0) notifyItemChanged(position);
    }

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
        holder.binding.tmdbTag.setVisibility(item.getTmdbId() > 0 ? View.VISIBLE : View.GONE);
        holder.binding.delete.setVisibility(delete ? View.VISIBLE : View.GONE);
        holder.binding.currentBorder.setVisibility(position == current ? View.VISIBLE : View.GONE);
        ImgUtil.load(item.getVodName(), item.getVodPic(), holder.binding.image);
        holder.setMarquee(holder.itemView.hasFocus());
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        super.onViewRecycled(holder);
        holder.setMarquee(false);
        holder.binding.imageWrapper.animate().cancel();
        holder.binding.imageWrapper.setScaleX(1f);
        holder.binding.imageWrapper.setScaleY(1f);
        holder.binding.imageWrapper.setTranslationZ(0f);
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
         * 261124 的放大只作用在图片容器上：红框和海报一起放大，卡名原地不动。
         * 以前放大的是整个 itemView，卡名跟着被推下去、溢出屏幕（用户截图里红框框到卡名那个 bug）。
         */
        private void animateFocus(boolean focused) {
            View target = binding.imageWrapper;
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
