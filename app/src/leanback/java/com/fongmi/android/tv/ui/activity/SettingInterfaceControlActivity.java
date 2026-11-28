package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ActivitySettingInterfaceControlBinding;
import com.fongmi.android.tv.databinding.AdapterPlayerButtonConfigBinding;
import com.fongmi.android.tv.setting.PlayerButtonSetting;
import com.fongmi.android.tv.theme.PlayerSettingsRowTheme;
import com.fongmi.android.tv.theme.ThemeController;
import com.fongmi.android.tv.ui.base.BaseActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * 接口按钮（对齐 5.5.6-261124 的 activity_setting_control 的「接口」一段：解析 / 选集 / 画质）
 */
public class SettingInterfaceControlActivity extends BaseActivity {

    private ActivitySettingInterfaceControlBinding mBinding;
    private final List<Item> items = new ArrayList<>();

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, SettingInterfaceControlActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivitySettingInterfaceControlBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        items.clear();
        items.add(new Item(PlayerButtonSetting.PARSE, R.string.parse));
        items.add(new Item(PlayerButtonSetting.EPISODES, R.string.play_episodes));
        items.add(new Item(PlayerButtonSetting.QUALITY, R.string.detail_quality));
        mBinding.recycler.setLayoutManager(new LinearLayoutManager(this));
        mBinding.recycler.setItemAnimator(null);
        mBinding.recycler.setAdapter(new ButtonAdapter());
        mBinding.recycler.post(() -> focus(0));
    }

    private void focus(int position) {
        RecyclerView.ViewHolder holder = mBinding.recycler.findViewHolderForAdapterPosition(position);
        if (holder != null) holder.itemView.findViewById(R.id.visible).requestFocus();
    }

    private void toggle(int position, int focusId) {
        if (position < 0 || position >= items.size()) return;
        Item item = items.get(position);
        PlayerButtonSetting.putVisible(item.id, !PlayerButtonSetting.isVisible(item.id));
        mBinding.recycler.getAdapter().notifyItemChanged(position);
        mBinding.recycler.post(() -> {
            RecyclerView.ViewHolder holder = mBinding.recycler.findViewHolderForAdapterPosition(position);
            if (holder != null) holder.itemView.findViewById(focusId).requestFocus();
        });
    }

    private record Item(String id, @StringRes int name) {
    }

    private class ButtonAdapter extends RecyclerView.Adapter<ButtonAdapter.ViewHolder> {

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new ViewHolder(AdapterPlayerButtonConfigBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            Item item = items.get(position);
            holder.binding.name.setText(item.name());
            boolean visible = PlayerButtonSetting.isVisible(item.id());
            holder.binding.visible.setImageResource(visible ? R.drawable.ic_player_button_visible : R.drawable.ic_player_button_hidden);
            holder.binding.visible.setSelected(visible);
            holder.binding.visible.setActivated(visible);
            holder.binding.up.setVisibility(android.view.View.GONE);
            holder.binding.down.setVisibility(android.view.View.GONE);
            PlayerSettingsRowTheme.apply(holder.binding.root, holder.binding.name, ThemeController.current(), visible);
            PlayerSettingsRowTheme.applySwitch(holder.binding.visible, ThemeController.current());
            holder.binding.root.setOnClickListener(view -> toggle(holder.getBindingAdapterPosition(), R.id.visible));
            holder.binding.visible.setOnClickListener(view -> toggle(holder.getBindingAdapterPosition(), view.getId()));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        private class ViewHolder extends RecyclerView.ViewHolder {

            private final AdapterPlayerButtonConfigBinding binding;

            ViewHolder(AdapterPlayerButtonConfigBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }
}
