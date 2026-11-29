package com.fongmi.android.tv.ui.adapter;

import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 261124 首页 V2 顶部菜单栏（navBar 右侧横滑）。
 *
 * <p>顺序固定：首页（小房子）/ 直播 / 搜索 / 历史 / 收藏 / 推送 / 设置；常态半透明白字无底色，
 * 聚焦时文字放大一点、底部红线从中间向两端展开，左右可无限循环。
 */
public class NavMenuAdapter extends RecyclerView.Adapter<NavMenuAdapter.ViewHolder> {

    private static final long LINE_MS = 220L;
    private static final float TEXT_NORMAL = 15f;
    private static final float TEXT_FOCUSED = 17f;

    public interface OnClickListener {
        void onNavClick(NavItem item);
    }

    public static class NavItem {

        private final String name;
        private final int action;
        private final int buttonId;

        public NavItem(String name, int action, int buttonId) {
            this.name = name;
            this.action = action;
            this.buttonId = buttonId;
        }

        public String getName() {
            return name;
        }

        public int getAction() {
            return action;
        }

        public int getButtonId() {
            return buttonId;
        }
    }

    private final OnClickListener listener;
    private final List<NavItem> items = new ArrayList<>();

    public NavMenuAdapter(OnClickListener listener) {
        this.listener = listener;
    }

    public void addAll(List<NavItem> list) {
        items.clear();
        items.addAll(list);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.adapter_nav_menu, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        NavItem item = items.get(position);
        holder.text.setText(item.getName());
        holder.item.setTag(R.id.navMenuText, position);
        holder.text.setTag(R.id.navMenuText, position);
        holder.item.setOnClickListener(v -> listener.onNavClick(item));
        holder.applyFocus(holder.item.isFocused(), false);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    public int positionOf(View view) {
        Object tag = view.getTag(R.id.navMenuText);
        return tag instanceof Integer ? (Integer) tag : -1;
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        private final View item;
        private final TextView text;
        private final View line;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            item = itemView;
            text = itemView.findViewById(R.id.navMenuText);
            line = itemView.findViewById(R.id.navMenuLine);
            item.setOnFocusChangeListener((v, hasFocus) -> applyFocus(hasFocus, true));
        }

        private void applyFocus(boolean focused, boolean animate) {
            float target = focused ? 1f : 0f;
            line.animate().cancel();
            if (animate) {
                line.animate().scaleX(target).setDuration(LINE_MS).setInterpolator(new DecelerateInterpolator()).start();
            } else {
                line.setScaleX(target);
            }
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, focused ? TEXT_FOCUSED : TEXT_NORMAL);
        }
    }
}
