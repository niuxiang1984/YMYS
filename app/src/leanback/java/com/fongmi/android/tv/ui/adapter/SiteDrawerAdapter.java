package com.fongmi.android.tv.ui.adapter;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Site;

import java.util.ArrayList;
import java.util.List;

/**
 * 261124 首页右侧抽屉的站点列表。
 *
 * <p>文案固定为「名称·分组」，39dp 行高，聚焦白底黑字，当前站点置为 selected。
 */
public class SiteDrawerAdapter extends RecyclerView.Adapter<SiteDrawerAdapter.ViewHolder> {

    public interface OnClickListener {
        void onSiteClick(Site item);
    }

    private final OnClickListener listener;
    private final List<Site> items = new ArrayList<>();
    private String selectedKey;

    public SiteDrawerAdapter(OnClickListener listener, String selectedKey) {
        this.listener = listener;
        this.selectedKey = selectedKey;
    }

    public void addAll(List<Site> list) {
        items.clear();
        items.addAll(list);
        notifyDataSetChanged();
    }

    public int indexOf(String key) {
        for (int i = 0; i < items.size(); i++) if (TextUtils.equals(items.get(i).getKey(), key)) return i;
        return items.isEmpty() ? -1 : 0;
    }

    public static String display(Site site) {
        String name = site.getDisplayName();
        List<String> groups = site.getGroups();
        String group = groups.isEmpty() ? "" : groups.get(0);
        String text = TextUtils.isEmpty(group) ? name : name + "·" + group;
        // 261124 的站点名分隔符是中点，配置里历史写法全是各种竖线（半角/全角/制表符都有）
        text = text.replaceAll("[\\u007C\\u01C0\\u2502\\u2503\\u2758\\u2759\\u23AA\\u23D0\\uFF5C\\uFE4F\\u3163\\u4E28]", "·");
        text = text.replaceAll("[\\u200B-\\u200D\\uFEFF]", "");
        return text.replaceAll("\\s*·\\s*", "·");
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.adapter_v2_site, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Site item = items.get(position);
        holder.text.setText(display(item));
        holder.item.setSelected(TextUtils.equals(item.getKey(), selectedKey));
        holder.item.setOnClickListener(v -> listener.onSiteClick(item));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        private final View item;
        private final TextView text;

        public ViewHolder(@NonNull View view) {
            super(view);
            item = view.findViewById(R.id.item);
            text = view.findViewById(R.id.text);
        }
    }
}
