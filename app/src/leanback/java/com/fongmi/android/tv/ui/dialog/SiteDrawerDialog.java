package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.impl.SiteListener;
import com.fongmi.android.tv.ui.adapter.SiteDrawerAdapter;

import java.util.ArrayList;
import java.util.List;

/**
 * 261124 首页 V2 的「切换站点」右侧抽屉。
 *
 * <p>整屏半透明压暗 + 右侧一列站点（屏宽 21%，从右侧滑入），行高 39dp 白底黑字聚焦，
 * 点选后回写首页站点。
 */
public class SiteDrawerDialog {

    private SiteDrawerDialog() {
    }

    public static SiteDrawerDialog create() {
        return new SiteDrawerDialog();
    }

    public void show(FragmentActivity activity) {
        if (activity == null || activity.isFinishing()) return;
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_v2_site);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setGravity(Gravity.TOP | Gravity.START);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.62f;
            window.setAttributes(lp);
            window.setWindowAnimations(R.style.Animation_V2_SiteDrawer);
        }
        View panel = dialog.findViewById(R.id.drawerPanel);
        panel.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN && (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE)) {
                dialog.dismiss();
                return true;
            }
            return false;
        });
        int screenWidth = activity.getResources().getDisplayMetrics().widthPixels;
        ViewGroup.LayoutParams lp = panel.getLayoutParams();
        lp.width = Math.round(screenWidth * 0.21f);
        panel.setLayoutParams(lp);
        List<Site> sites = new ArrayList<>(VodConfig.get().getSites());
        String selectedKey = VodConfig.get().getHome().getKey();
        SiteDrawerAdapter adapter = new SiteDrawerAdapter(item -> {
            SiteListener listener = activity instanceof SiteListener ? (SiteListener) activity : null;
            if (listener != null) listener.setSite(item);
            dialog.dismiss();
        }, selectedKey);
        adapter.addAll(sites);
        androidx.recyclerview.widget.RecyclerView recycler = (androidx.recyclerview.widget.RecyclerView) dialog.findViewById(R.id.drawerRecycler);
        recycler.setLayoutManager(new LinearLayoutManager(activity));
        recycler.setAdapter(adapter);
        recycler.setItemAnimator(null);
        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN && (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE)) {
                dialog.dismiss();
                return true;
            }
            return false;
        });
        dialog.show();
        int index = adapter.indexOf(selectedKey);
        recycler.post(() -> {
            if (index >= 0) ((LinearLayoutManager) recycler.getLayoutManager()).scrollToPositionWithOffset(index, 0);
            recycler.post(() -> {
                androidx.recyclerview.widget.RecyclerView.ViewHolder holder = recycler.findViewHolderForAdapterPosition(Math.max(index, 0));
                if (holder != null) holder.itemView.requestFocus();
                else recycler.requestFocus();
            });
        });
    }
}
