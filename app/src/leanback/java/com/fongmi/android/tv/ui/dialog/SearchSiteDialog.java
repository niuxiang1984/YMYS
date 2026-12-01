package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.AppCompatImageView;
import androidx.appcompat.widget.LinearLayoutCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.ui.helper.MouseSupport;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 5.5.6 搜索弹窗里点「小房子」出来的右侧站点面板（261124 dialog_search_site + rw2 一比一移植）。
 *
 * <p>整高贴右、深色半透明底、不压暗之外无动画；顶部「全选 / 全不选」，下面 39dp 一行站点名 +
 * 20dp 勾选圆圈。勾掉哪个站点，跨站搜索就不再搜它，chips 行也随之少一个。
 */
public class SearchSiteDialog {

    public interface Listener {
        void onChanged();
    }

    /** 面板宽 192dp（实测 384px @density2）。 */
    private static final int PANEL_WIDTH_DP = 192;

    /** 被勾掉的站点 key，全局记一份，重开搜索弹窗时沿用。 */
    private static final Set<String> DISABLED = new HashSet<>();

    private final Context context;
    private final List<Site> sites = new ArrayList<>();

    private Dialog dialog;
    private RecyclerView recycler;
    private Adapter adapter;
    private Listener listener;
    private Runnable dismissCallback;
    private LinearLayoutCompat allBtn;
    private LinearLayoutCompat noneBtn;

    private SearchSiteDialog(Context context) {
        this.context = context;
    }

    public static SearchSiteDialog create(Context context) {
        return new SearchSiteDialog(context);
    }

    public static boolean isEnabled(String key) {
        return !TextUtils.isEmpty(key) && !DISABLED.contains(key);
    }

    public SearchSiteDialog sites(List<Site> items) {
        sites.clear();
        if (items != null) sites.addAll(items);
        return this;
    }

    public SearchSiteDialog listener(Listener listener) {
        this.listener = listener;
        return this;
    }

    /** 面板关掉（返回键 / 点面板外）时回调，宿主借此把焦点还给小房子。 */
    public SearchSiteDialog onDismiss(Runnable callback) {
        this.dismissCallback = callback;
        return this;
    }

    public void show() {
        dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_search_site);
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setWindowAnimations(0);
            window.setGravity(Gravity.END);
            WindowManager.LayoutParams params = window.getAttributes();
            params.width = ResUtil.dp2px(PANEL_WIDTH_DP);
            params.height = WindowManager.LayoutParams.MATCH_PARENT;
            params.dimAmount = 0.3f;
            // 面板是右对齐、只占一窄条的窗口，点左边空白属于「窗口外」，普通窗口收不到这个触摸，
            // 必须显式要 WATCH_OUTSIDE_TOUCH，否则鼠标点空白关不掉。
            params.flags |= WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
            window.setAttributes(params);
            window.setLayout(params.width, params.height);
        }
        allBtn = dialog.findViewById(R.id.searchAll);
        noneBtn = dialog.findViewById(R.id.searchNone);
        recycler = dialog.findViewById(R.id.searchSiteRecycler);

        recycler.setLayoutManager(new LinearLayoutManager(context));
        recycler.setItemAnimator(null);
        recycler.setHasFixedSize(false);
        adapter = new Adapter();
        recycler.setAdapter(adapter);

        allBtn.setOnClickListener(v -> selectAll());
        noneBtn.setOnClickListener(v -> selectNone());
        allBtn.setOnKeyListener(this::onActionKey);
        noneBtn.setOnKeyListener(this::onActionKey);

        updateActions();
        recycler.post(() -> {
            if (adapter != null && adapter.getItemCount() > 0) requestFirst();
        });
        dialog.setOnDismissListener(d -> {
            if (dismissCallback != null) dismissCallback.run();
        });
        dialog.show();
        window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ResUtil.dp2px(PANEL_WIDTH_DP), WindowManager.LayoutParams.MATCH_PARENT);
            // 鼠标 hover 也要能移动面板里的焦点
            MouseSupport.install(window.getDecorView());
            MouseSupport.enableTouchFocus(window.getDecorView(), () -> dialog.dismiss());
        }
    }

    private boolean onActionKey(View v, int keyCode, KeyEvent event) {
        // 顶部两个按钮按「下」进列表
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.getAction() == KeyEvent.ACTION_DOWN) {
            requestFirst();
            return true;
        }
        return false;
    }

    private void requestFirst() {
        if (recycler == null) return;
        RecyclerView.ViewHolder holder = recycler.findViewHolderForAdapterPosition(0);
        if (holder != null) holder.itemView.requestFocus();
        else recycler.post(() -> {
            RecyclerView.ViewHolder again = recycler.findViewHolderForAdapterPosition(0);
            if (again != null) again.itemView.requestFocus();
        });
    }

    private void selectAll() {
        DISABLED.clear();
        refresh();
    }

    private void selectNone() {
        DISABLED.clear();
        for (Site site : sites) if (!TextUtils.isEmpty(site.getKey())) DISABLED.add(site.getKey());
        refresh();
    }

    private void refresh() {
        if (adapter != null) adapter.notifyDataSetChanged();
        updateActions();
        if (listener != null) listener.onChanged();
    }

    private void updateActions() {
        boolean all = true;
        boolean none = true;
        for (Site site : sites) {
            if (TextUtils.isEmpty(site.getKey())) continue;
            boolean on = isEnabled(site.getKey());
            if (!on) all = false;
            if (on) none = false;
        }
        if (sites.isEmpty()) {
            all = false;
            none = false;
        }
        if (allBtn != null) allBtn.setSelected(all);
        if (noneBtn != null) noneBtn.setSelected(none);
    }

    public void dismiss() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    private class Adapter extends RecyclerView.Adapter<Adapter.Holder> {

        class Holder extends RecyclerView.ViewHolder {
            private final LinearLayoutCompat root;
            private final TextView text;
            private final AppCompatImageView check;

            Holder(@NonNull View itemView) {
                super(itemView);
                root = itemView.findViewById(R.id.searchSiteItem);
                text = itemView.findViewById(R.id.searchSiteText);
                check = itemView.findViewById(R.id.searchSiteCheck);
            }

            void bind(Site site) {
                text.setText(site.getName());
                boolean checked = isEnabled(site.getKey());
                // 用父容器的 selected 态驱动勾选圆圈（selector_check_circle 走 state_selected）
                root.setSelected(checked);
                check.setVisibility(View.VISIBLE);
                root.setOnClickListener(v -> {
                    if (TextUtils.isEmpty(site.getKey())) return;
                    if (DISABLED.contains(site.getKey())) DISABLED.remove(site.getKey());
                    else DISABLED.add(site.getKey());
                    root.setSelected(isEnabled(site.getKey()));
                    updateActions();
                    if (listener != null) listener.onChanged();
                });
            }
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_search_site, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            holder.bind(sites.get(position));
        }

        @Override
        public int getItemCount() {
            return sites.size();
        }
    }
}
