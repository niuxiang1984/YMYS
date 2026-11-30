package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.ItemBridgeAdapter;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Style;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.ui.custom.TypingDotsView;
import com.fongmi.android.tv.ui.presenter.VodPresenter;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * 5.5.6-9 首页长按卡片的「换源 / 搜索结果」弹窗（f63 + dialog_source 一比一移植）。
 *
 * <p>屏宽 82%、居中、不压暗背景、无窗口动画；顶部「换源」红标 + 关键词，下面「搜索结果」
 * 红条 + 结果卡片网格（120×180，聚焦红框）。点结果只回调宿主去开详情，<b>自己不 dismiss</b>，
 * 所以进详情再返回时弹窗还在、焦点仍停在刚才那张卡上——这正是 5569 的行为。
 */
public class SourceSearchDialog implements VodPresenter.OnClickListener {

    public interface Listener {
        void onItemClick(Vod item);
    }

    private static final int RENDER_BATCH_SIZE = 8;

    private final List<Vod> pending = new ArrayList<>();
    private final ArrayObjectAdapter adapter;
    private final Context context;
    private Dialog dialog;
    private Listener listener;
    private String keyword = "";
    private HorizontalGridView recycler;
    private TextView keywordView;
    private TextView resultCount;
    private TypingDotsView progress;
    private TextView empty;
    private boolean draining;
    private boolean firstFocused;
    private boolean finished;
    private int progressCurrent;
    private int progressTotal;

    private SourceSearchDialog(Context context) {
        this.context = context;
        // 卡片 120×180dip（size 传的是 px，必须换算），plain=true 隐藏站点/年份/备注角标，
        // 与 5569 adapter_vod_rect_search.xml 的“纯海报 + 名称”一致
        int w = ResUtil.dp2px(120);
        int h = ResUtil.dp2px(180);
        this.adapter = new ArrayObjectAdapter(new VodPresenter(this, Style.rect(), new int[]{w, h}, true));
    }

    public static SourceSearchDialog create(Context context) {
        return new SourceSearchDialog(context);
    }

    public SourceSearchDialog keyword(String keyword) {
        this.keyword = keyword == null ? "" : keyword;
        if (keywordView != null) keywordView.setText(this.keyword);
        return this;
    }

    public SourceSearchDialog listener(Listener listener) {
        this.listener = listener;
        return this;
    }

    public void show() {
        dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_source);
        dialog.setCanceledOnTouchOutside(false);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            // 5569 的换源弹窗也不压暗、无动画
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setWindowAnimations(0);
            window.setGravity(Gravity.CENTER);
            DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            // f63.c0(0.82f)：窗口宽度占屏 82%
            int width = Math.round(metrics.widthPixels * 0.82f);
            int height = Math.round(metrics.heightPixels * 0.80f);
            window.setLayout(width, height);
        }
        keywordView = dialog.findViewById(R.id.sourceKeyword);
        resultCount = dialog.findViewById(R.id.sourceResultCount);
        recycler = dialog.findViewById(R.id.sourceRecycler);
        progress = dialog.findViewById(R.id.sourceProgress);
        empty = dialog.findViewById(R.id.sourceEmpty);
        keywordView.setText(keyword);
        recycler.setHorizontalSpacing(ResUtil.dp2px(12));
        recycler.setVerticalSpacing(ResUtil.dp2px(12));
        recycler.setAdapter(new ItemBridgeAdapter(adapter));
        updateProgress();
        drainPending();
        dialog.setOnDismissListener(d -> pending.clear());
        dialog.show();
    }

    public boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }

    public void dismiss() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    public void addAll(List<Vod> items) {
        if (items == null || items.isEmpty()) return;
        pending.addAll(items);
        drainPending();
        updateProgress();
    }

    public void setProgress(int current, int total, boolean finished) {
        this.progressCurrent = Math.max(0, current);
        this.progressTotal = Math.max(0, total);
        this.finished = finished || this.progressCurrent >= this.progressTotal;
        updateProgress();
    }

    private void drainPending() {
        if (recycler == null || pending.isEmpty()) {
            updateProgress();
            return;
        }
        if (draining) return;
        draining = true;
        recycler.post(this::drainNextBatch);
    }

    private void drainNextBatch() {
        if (recycler == null) {
            draining = false;
            return;
        }
        if (pending.isEmpty()) {
            draining = false;
            updateProgress();
            return;
        }
        int start = adapter.size();
        int count = Math.min(RENDER_BATCH_SIZE, pending.size());
        List<Vod> batch = new ArrayList<>(pending.subList(0, count));
        pending.subList(0, count).clear();
        adapter.addAll(start, batch);
        if (start == 0 && !firstFocused) {
            firstFocused = true;
            recycler.post(() -> {
                recycler.setSelectedPosition(0);
                recycler.requestFocus();
            });
        }
        if (pending.isEmpty()) draining = false;
        else recycler.postDelayed(this::drainNextBatch, 16);
        updateProgress();
    }

    private void updateProgress() {
        if (recycler == null) return;
        int count = adapter.size() + pending.size();
        resultCount.setText(count > 0 ? String.valueOf(count) : "");
        boolean searching = !finished || !pending.isEmpty() || draining;
        progress.setVisibility(searching ? View.VISIBLE : View.GONE);
        if (count > 0) {
            empty.setVisibility(View.GONE);
            recycler.setVisibility(View.VISIBLE);
        } else if (finished) {
            progress.setVisibility(View.GONE);
            empty.setVisibility(View.VISIBLE);
            recycler.setVisibility(View.GONE);
        } else {
            empty.setVisibility(View.GONE);
        }
    }

    @Override
    public void onItemClick(Vod item) {
        // 关键：不 dismiss，进详情返回后弹窗和焦点都保留（5569 f63.j(Vod) 的做法）
        if (listener != null) listener.onItemClick(item);
    }

    @Override
    public boolean onLongClick(Vod item) {
        return false;
    }
}
