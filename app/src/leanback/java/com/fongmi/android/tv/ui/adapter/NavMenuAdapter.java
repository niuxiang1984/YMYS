package com.fongmi.android.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 首页 V2 顶部菜单栏（navBar 右侧横滑）。
 *
 * <p>条目是"功能入口"而非站点列表：点播 / 搜索 / 收藏 / 历史 / 直播 / 设置 + 换站点。
 * 胶囊底色取原件 {@code bg_v2_site}（#e6202630），聚焦与选中都是设置页同款白框。
 */
public class NavMenuAdapter extends RecyclerView.Adapter<NavMenuAdapter.ViewHolder> {

    public static final int ACTION_SITE = -1;

    public interface OnClickListener {
        void onNavClick(NavItem item);
    }

    public static class NavItem {

        private final String name;
        private final int action;

        public NavItem(String name, int action) {
            this.name = name;
            this.action = action;
        }

        public String getName() {
            return name;
        }

        public int getAction() {
            return action;
        }
    }

    private final OnClickListener listener;
    private final List<NavItem> items = new ArrayList<>();
    private String selectedName;

    public NavMenuAdapter(OnClickListener listener) {
        this.listener = listener;
    }

    public void addAll(List<NavItem> list) {
        items.clear();
        items.addAll(list);
        notifyDataSetChanged();
    }

    public void setSelected(String name) {
        selectedName = name;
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
        holder.text.setSelected(item.getName().equals(selectedName));
        holder.text.setOnClickListener(v -> listener.onNavClick(item));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        private final TextView text;

        public ViewHolder(@NonNull android.view.View itemView) {
            super(itemView);
            text = itemView.findViewById(R.id.navMenuText);
        }
    }
}
