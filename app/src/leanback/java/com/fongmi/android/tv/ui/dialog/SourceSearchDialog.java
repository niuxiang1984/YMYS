package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.Presenter;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.ItemSourceSearchBinding;
import com.fongmi.android.tv.ui.custom.TypingDotsView;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * 5.5.6-9 首页长按卡片的「搜索」弹窗（f63 + dialog_source 一比一移植）。
 *
 * <p>屏宽 82%、居中、不压暗背景、无窗口动画；顶部「搜索」红标 + 关键词 + 「N 个条目 · M 个站点 ·
 * a/b」，第二行站点 chips（小房子回全部站点），下面「搜索结果」红条 + 两行结果网格
 * （120×180 海报 + 左上备注 + 图下名称）。点结果只回调宿主去开详情，<b>自己不 dismiss</b>，
 * 所以进详情再返回时弹窗还在、焦点仍停在刚才那张卡上。
 */
public class SourceSearchDialog {

    public interface Listener {
        void onItemClick(Vod item);
    }

    private final Context context;
    private final List<Vod> all = new ArrayList<>();
    private final List<Site> sites = new ArrayList<>();
    private final ArrayObjectAdapter resultAdapter;
    private final ArrayObjectAdapter siteAdapter;

    private Dialog dialog;
    private Listener listener;
    private String keyword = "";
    private String siteFilter = "";
    private HorizontalGridView recycler;
    private HorizontalGridView siteRecycler;
    private TextView keywordView;
    private TextView resultCount;
    private TextView badge;
    private TextView empty;
    private View siteLayout;
    private View homeBtn;
    private TypingDotsView progress;

    private int progressCurrent;
    private int progressTotal;
    private boolean finished;
    private boolean firstFocused;
    private Runnable dismissCallback;
    private Runnable backCallback;

    private SourceSearchDialog(Context context) {
        this.context = context;
        this.resultAdapter = new ArrayObjectAdapter(new ResultPresenter());
        this.siteAdapter = new ArrayObjectAdapter(new SitePresenter());
    }

    public static SourceSearchDialog create(Context context) {
        return new SourceSearchDialog(context);
    }

    public SourceSearchDialog keyword(String keyword) {
        this.keyword = keyword == null ? "" : keyword;
        if (keywordView != null) keywordView.setText(this.keyword);
        return this;
    }

    public SourceSearchDialog sites(List<Site> sites) {
        this.sites.clear();
        if (sites != null) this.sites.addAll(sites);
        // 默认不过滤，显示全部站点的结果（5569 打开时就是 224 条全部）
        this.siteFilter = "";
        rebuildSites();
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
            // 5569 的弹窗也不压暗、无动画
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setWindowAnimations(0);
            window.setGravity(Gravity.CENTER);
            DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            // 261124 f63 的真实算法：宽 = 屏宽 0.82；高 = min(360dp, 屏高dp * 0.65)，再换算成 px
            int width = Math.round(metrics.widthPixels * 0.82f);
            int heightDp = Math.min(360, Math.round(metrics.heightPixels / metrics.density * 0.65f));
            int height = ResUtil.dp2px(heightDp);
            window.setLayout(width, height);
        }
        badge = dialog.findViewById(R.id.sourceBadge);
        keywordView = dialog.findViewById(R.id.sourceKeyword);
        resultCount = dialog.findViewById(R.id.sourceResultCount);
        recycler = dialog.findViewById(R.id.sourceRecycler);
        siteRecycler = dialog.findViewById(R.id.sourceSiteRecycler);
        siteLayout = dialog.findViewById(R.id.sourceSiteLayout);
        homeBtn = dialog.findViewById(R.id.sourceHomeBtn);
        progress = dialog.findViewById(R.id.sourceProgress);
        empty = dialog.findViewById(R.id.sourceEmpty);

        // 5569 顶栏是「搜索」红标，右边紧跟计数（不单独显示关键词）
        badge.setText(R.string.source_search_badge);
        keywordView.setVisibility(View.GONE);

        // 261124 f63.b0()：结果区只有 1 行（不设 setNumRows，默认 1 行），行高 WRAP_CONTENT、
        // 间距 16dp、无 item 动画、focus 定位 0，横向滚动
        recycler.setNumRows(1);
        recycler.setRowHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
        recycler.setHorizontalSpacing(ResUtil.dp2px(16));
        recycler.setFocusScrollStrategy(HorizontalGridView.FOCUS_SCROLL_ALIGNED);
        recycler.setItemAnimator(null);
        recycler.setAnimateChildLayout(false);
        recycler.setClipChildren(false);
        recycler.setClipToPadding(false);
        recycler.setAdapter(new ItemBridgeAdapter(resultAdapter));

        // 站点 chips 行：间距 12dp、行高 WRAP_CONTENT、无动画
        siteRecycler.setHorizontalSpacing(ResUtil.dp2px(12));
        siteRecycler.setRowHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
        siteRecycler.setItemAnimator(null);
        siteRecycler.setAnimateChildLayout(false);
        siteRecycler.setClipChildren(false);
        siteRecycler.setClipToPadding(false);
        siteRecycler.setAdapter(new ItemBridgeAdapter(siteAdapter));

        homeBtn.setOnClickListener(v -> {
            siteFilter = "";
            rebuildSites();
            rebuildResults();
            recycler.requestFocus();
        });

        rebuildSites();
        updateProgress();
        dialog.setOnDismissListener(d -> {
            if (dismissCallback != null) dismissCallback.run();
        });
        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (keyCode == android.view.KeyEvent.KEYCODE_BACK && event.getAction() == android.view.KeyEvent.ACTION_UP) {
                if (backCallback != null) backCallback.run();
                dismiss();
                return true;
            }
            return false;
        });
        dialog.show();
    }

    public String keyword() {
        return keyword;
    }

    /** 焦点停在结果里的第 index 张（Activity 重建后恢复用）。 */
    public void select(int index) {
        if (recycler == null) return;
        recycler.post(() -> {
            if (resultAdapter.size() == 0) return;
            recycler.setSelectedPosition(Math.min(Math.max(0, index), resultAdapter.size() - 1));
            recycler.requestFocus();
        });
    }

    public int selected() {
        return recycler == null ? 0 : recycler.getSelectedPosition();
    }

    public SourceSearchDialog onDismiss(Runnable callback) {
        this.dismissCallback = callback;
        return this;
    }

    /** 用户自己按 BACK 关掉弹窗（Activity 被系统销毁导致的 dismiss 不算）。 */
    public SourceSearchDialog onBack(Runnable callback) {
        this.backCallback = callback;
        return this;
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
        all.addAll(items);
        if (recycler == null) return;
        // 增量追加，避免每来一批就 clear 重建（重建会让海报闪一下、焦点跳）
        for (Vod vod : items) {
            if (TextUtils.isEmpty(siteFilter) || TextUtils.equals(siteFilter, vod.getSiteKey())) resultAdapter.add(vod);
        }
        if (!firstFocused && resultAdapter.size() > 0) focusFirst();
        updateProgress();
    }

    public void setProgress(int current, int total, boolean finished) {
        this.progressCurrent = Math.max(0, current);
        this.progressTotal = Math.max(0, total);
        this.finished = finished || this.progressCurrent >= this.progressTotal;
        updateProgress();
    }

    private void rebuildSites() {
        if (siteAdapter == null) return;
        siteAdapter.clear();
        for (Site site : sites) siteAdapter.add(site);
        if (siteLayout != null) siteLayout.setVisibility(sites.isEmpty() ? View.INVISIBLE : View.VISIBLE);
    }

    /** 结果按当前站点过滤后重画（f63 里站点 chips 就是切结果集）。 */
    private void rebuildResults() {
        if (recycler == null) return;
        int selected = recycler.getSelectedPosition();
        boolean hasFocus = recycler.hasFocus();
        resultAdapter.clear();
        for (Vod vod : all) {
            if (TextUtils.isEmpty(siteFilter) || TextUtils.equals(siteFilter, vod.getSiteKey())) resultAdapter.add(vod);
        }
        int size = resultAdapter.size();
        if (size > 0) {
            recycler.post(() -> {
                recycler.setSelectedPosition(selected < size ? selected : 0);
                if (hasFocus || firstFocused) recycler.requestFocus();
            });
            if (!firstFocused) {
                firstFocused = true;
                recycler.post(() -> {
                    recycler.setSelectedPosition(0);
                    recycler.requestFocus();
                });
            }
        }
        updateEmpty();
    }

    private void focusFirst() {
        if (firstFocused || recycler == null || resultAdapter.size() == 0) return;
        firstFocused = true;
        recycler.post(() -> {
            recycler.setSelectedPosition(0);
            recycler.requestFocus();
        });
    }

    private void updateEmpty() {
        if (recycler == null) return;
        boolean has = resultAdapter.size() > 0;
        recycler.setVisibility(has ? View.VISIBLE : View.GONE);
        empty.setVisibility(has || !finished ? View.GONE : View.VISIBLE);
    }

    private void updateProgress() {
        if (recycler == null) return;
        String count = context.getString(R.string.source_search_count, all.size(), sites.size(), progressCurrent, progressTotal);
        resultCount.setText(count);
        progress.setVisibility(finished || resultAdapter.size() > 0 ? View.GONE : View.VISIBLE);
        updateEmpty();
    }

    /** 261124 q01.O(rect) + q01.v()：7 列，宽 =（屏宽 - 48dp - 6*16dp）/ 7。 */
    private int cardWidth() {
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        int columns = 7;
        int reserve = ResUtil.dp2px(48) + ResUtil.dp2px((columns - 1) * 16);
        return Math.max(ResUtil.dp2px(80), (metrics.widthPixels - reserve) / columns);
    }

    /** 261124 pr3.L0(view, scale, focused, animate)：以中心为轴缩放，150ms。 */
    private static void scale(View v, float s, boolean animate) {
        v.setPivotX(v.getWidth() / 2f);
        v.setPivotY(v.getHeight() / 2f);
        if (!animate) {
            v.animate().cancel();
            v.setScaleX(s);
            v.setScaleY(s);
            return;
        }
        v.animate().scaleX(s).scaleY(s).setDuration(150).start();
    }

    private class ResultPresenter extends Presenter {

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent) {
            ItemSourceSearchBinding binding = ItemSourceSearchBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
            ViewHolder holder = new ViewHolder(binding.getRoot());
            holder.view.setTag(binding);
            return holder;
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, Object object) {
            ItemSourceSearchBinding binding = (ItemSourceSearchBinding) holder.view.getTag();
            Vod vod = (Vod) object;
            binding.name.setText(vod.getName());
            String remarks = vod.getRemarks();
            binding.remark.setText(remarks);
            binding.remark.setVisibility(TextUtils.isEmpty(remarks) ? View.GONE : View.VISIBLE);
            // 261124 q01.O(Style.rect())：宽 =（屏宽 - 48dp - (列数-1)*16dp）/ 列数，高 = 宽*1.5
            // 1920 屏、7 列 → 233×349px（与参考截图逐像素一致），名字最大宽度同卡宽
            int cardW = cardWidth();
            int cardH = (int) (cardW * 1.5f);
            ViewGroup.LayoutParams imageParams = binding.image.getLayoutParams();
            if (imageParams.width != cardW || imageParams.height != cardH) {
                imageParams.width = cardW;
                imageParams.height = cardH;
                binding.image.setLayoutParams(imageParams);
            }
            if (binding.name.getMaxWidth() != cardW) binding.name.setMaxWidth(cardW);
            ImgUtil.load(vod.getName(), vod.getPic(), binding.image, true);
            // 5569 参考图里对焦卡与邻卡等宽、图下名称同基线，所以结果卡不做 1.08 放大
            // 关键：不 dismiss，进详情返回后弹窗和焦点都保留（261124 f63.j(Vod) 的做法）
            binding.getRoot().setOnClickListener(v -> {
                if (listener != null) listener.onItemClick(vod);
            });
        }

        @Override
        public void onUnbindViewHolder(@NonNull ViewHolder holder) {
            ItemSourceSearchBinding binding = (ItemSourceSearchBinding) holder.view.getTag();
            if (binding != null) binding.image.setImageDrawable(null);
        }
    }

    private class SitePresenter extends Presenter {

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent) {
            return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_source_site_chip, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, Object object) {
            Site site = (Site) object;
            TextView chip = (TextView) holder.view;
            chip.setText(site.getName());
            boolean selected = TextUtils.equals(site.getKey(), siteFilter);
            chip.setSelected(selected);
            // 261124 f33：chip 放大到 1.08（5569 实测：对焦的 chip 从 52 长到 56，被选中的也一样）
            boolean big = selected;
            scale(chip, big ? 1.08f : 1f, false);
            chip.setOnFocusChangeListener((v, hasFocus) -> scale(v, hasFocus || v.isSelected() ? 1.08f : 1f, true));
            chip.setOnClickListener(v -> {
                siteFilter = site.getKey();
                rebuildSites();
                rebuildResults();
                recycler.requestFocus();
            });
        }

        @Override
        public void onUnbindViewHolder(@NonNull ViewHolder holder) {
        }
    }
}
