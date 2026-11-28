package com.fongmi.android.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.AdapterPlayerButtonConfigBinding;
import com.fongmi.android.tv.setting.PlayerButtonSetting;
import com.fongmi.android.tv.theme.PlayerSettingsRowTheme;
import com.fongmi.android.tv.theme.ThemeController;

import java.util.ArrayList;
import java.util.List;

/**
 * 控制栏按钮键位表适配器：子页（播放按钮）与旧弹窗共用同一套按钮数据与排序逻辑。
 */
public class PlayerButtonAdapter extends RecyclerView.Adapter<PlayerButtonAdapter.ViewHolder> {

    private final RecyclerView recycler;
    private final Runnable onChange;
    private final List<PlayerButtonSetting.Item> items = new ArrayList<>();

    public PlayerButtonAdapter(RecyclerView recycler, Runnable onChange) {
        this.recycler = recycler;
        this.onChange = onChange;
        setHasStableIds(true);
    }

    public void reload() {
        items.clear();
        items.addAll(PlayerButtonSetting.getItems());
        notifyDataSetChanged();
    }

    public int getVisibleCount() {
        int count = 0;
        for (PlayerButtonSetting.Item item : items) if (item.visible()) count++;
        return count;
    }

    public int getTotalCount() {
        return items.size();
    }

    public void focusFirst() {
        focus(0, R.id.visible);
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterPlayerButtonConfigBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        PlayerButtonSetting.Item item = items.get(position);
        holder.binding.name.setText(item.name());
        holder.binding.visible.setImageResource(item.visible() ? R.drawable.ic_player_button_visible : R.drawable.ic_player_button_hidden);
        holder.binding.visible.setContentDescription(recycler.getContext().getString(item.visible() ? R.string.setting_show : R.string.setting_hide));
        holder.binding.visible.setSelected(item.visible());
        holder.binding.visible.setActivated(item.visible());
        holder.binding.up.setText(null);
        holder.binding.down.setText(null);
        holder.binding.up.setEnabled(position > 0);
        holder.binding.up.setFocusable(position > 0);
        holder.binding.down.setEnabled(position < items.size() - 1);
        holder.binding.down.setFocusable(position < items.size() - 1);
        PlayerSettingsRowTheme.apply(holder.binding.root, holder.binding.name, ThemeController.current(), item.visible());
        PlayerSettingsRowTheme.applySwitch(holder.binding.visible, ThemeController.current());
        holder.binding.root.setOnClickListener(view -> toggle(holder.getBindingAdapterPosition(), R.id.visible));
        holder.binding.visible.setOnClickListener(view -> toggle(holder.getBindingAdapterPosition(), view.getId()));
        holder.binding.up.setOnClickListener(view -> move(-1, holder.getBindingAdapterPosition(), view.getId()));
        holder.binding.down.setOnClickListener(view -> move(1, holder.getBindingAdapterPosition(), view.getId()));
        setFocusNavigation(holder);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @Override
    public long getItemId(int position) {
        if (position < 0 || position >= items.size()) return RecyclerView.NO_ID;
        return items.get(position).id().hashCode() & 0xffffffffL;
    }

    private void toggle(int position, int focusId) {
        if (position == RecyclerView.NO_POSITION || position < 0 || position >= items.size()) return;
        PlayerButtonSetting.Item item = items.get(position);
        boolean visible = !item.visible();
        PlayerButtonSetting.putVisible(item.id(), visible);
        items.set(position, item.withVisible(visible));
        notifyItemChanged(position);
        focus(position, focusId);
        if (onChange != null) onChange.run();
    }

    private void move(int offset, int position, int focusId) {
        if (position == RecyclerView.NO_POSITION) return;
        int target = Math.max(0, Math.min(items.size() - 1, position + offset));
        if (position == target) return;
        PlayerButtonSetting.Item item = items.remove(position);
        items.add(target, item);
        PlayerButtonSetting.putOrder(getIds());
        notifyItemMoved(position, target);
        notifyItemRangeChanged(Math.min(position, target), Math.abs(position - target) + 1);
        focus(target, focusId);
        if (onChange != null) onChange.run();
    }

    private void focus(int position, int focusId) {
        if (position < 0 || position >= items.size()) {
            recycler.requestFocus();
            return;
        }
        recycler.post(() -> requestFocus(position, focusId, true));
    }

    private void requestFocus(int position, int focusId, boolean allowScroll) {
        RecyclerView.ViewHolder viewHolder = recycler.findViewHolderForAdapterPosition(position);
        if (!(viewHolder instanceof ViewHolder holder)) {
            if (allowScroll) {
                RecyclerView.LayoutManager layoutManager = recycler.getLayoutManager();
                if (layoutManager instanceof LinearLayoutManager manager) manager.scrollToPositionWithOffset(position, recycler.getPaddingTop());
                else recycler.scrollToPosition(position);
                recycler.post(() -> requestFocus(position, focusId, false));
            }
            return;
        }
        if (!requestFocus(holder, focusId)) recycler.requestFocus();
    }

    private boolean requestFocus(ViewHolder holder, int focusId) {
        View view = holder.itemView.findViewById(focusId);
        return requestFocus(view) || requestFocus(holder.binding.visible) || requestFocus(holder.binding.up) || requestFocus(holder.binding.down);
    }

    private boolean requestFocus(View view) {
        return view != null && view.isShown() && view.isEnabled() && view.isFocusable() && view.requestFocus();
    }

    private void setFocusNavigation(ViewHolder holder) {
        boolean up = holder.binding.up.isEnabled();
        boolean down = holder.binding.down.isEnabled();
        holder.binding.visible.setNextFocusLeftId(R.id.visible);
        holder.binding.visible.setNextFocusRightId(up ? R.id.up : down ? R.id.down : R.id.visible);
        holder.binding.up.setNextFocusLeftId(R.id.visible);
        holder.binding.up.setNextFocusRightId(down ? R.id.down : R.id.up);
        holder.binding.down.setNextFocusLeftId(up ? R.id.up : R.id.visible);
        holder.binding.down.setNextFocusRightId(R.id.down);
    }

    private List<String> getIds() {
        List<String> ids = new ArrayList<>();
        for (PlayerButtonSetting.Item item : items) ids.add(item.id());
        return ids;
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterPlayerButtonConfigBinding binding;

        ViewHolder(AdapterPlayerButtonConfigBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
