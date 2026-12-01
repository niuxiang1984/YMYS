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
 * 5.5.6-9 首页长按卡片的「搜索」弹窗（f63 + dialog_source 一比一移植，261124 行为照搬）。
 *
 * <p>屏宽 82%、居中、不压暗背景、无窗口动画；顶部「搜索」红标 + 计数，第二行小房子 + 站点 chips，
 * 下面「搜索结果」红条 + 单行结果网格（233×349 海报 + 左上备注胶囊 + 图下名称）。
 *
 * <p>交互（与 5569/261124 实测一致）：
 * <ul>
 * <li>chip 获得焦点即「预览」——结果立刻按该站点过滤，但焦点仍停在 chip 上，不算提交；</li>
 * <li>焦点离开 chips 行（去小房子或去结果）时，未提交的预览回滚到上次提交的站点；</li>
 * <li>chip 上按确定才提交：chip 变成红描边、焦点跳到结果第一张卡；</li>
 * <li>点小房子弹出右侧整高站点面板（全选 / 全不选 / 逐站点勾选），改动会重新发起搜索；</li>
 * <li>点弹窗外空白处即关闭；点结果进详情不 dismiss，返回后弹窗与焦点都还原。</li>
 * </ul>
 */
public class SourceSearchDialog {

    public interface Listener {
        void onItemClick(Vod item);

        /** 站点面板里勾选变化：宿主拿新的可用站点列表重新发起搜索。 */
        void onSitesChanged(List<Site> sites);
    }

    private final Context context;
    private final List<Vod> all = new ArrayList<>();
    private final List<Site> sites = new ArrayList<>();
    /** 当前 chips 行实际展示的站点（261124：只显示搜到结果的站点）。 */
    private final List<Site> shownSites = new ArrayList<>();
    private final ArrayObjectAdapter resultAdapter;
    private final ArrayObjectAdapter siteAdapter;
    private boolean chipFocusStarted;

    private Dialog dialog;
    private Listener listener;
    private String keyword = "";
    /** 当前正在展示的结果过滤（含 chip 焦点预览）。 */
    private String siteFilter = "";
    /** 已提交的过滤（chip 按确定才改），看 chip 的红描边看这个。 */
    private String committedFilter = "";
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
    private boolean suppressDismiss;
    private final Runnable rollback = () -> {
        if (siteRecycler != null && siteRecycler.hasFocus()) return;
        if (TextUtils.equals(siteFilter, committedFilter)) return;
        siteFilter = committedFilter;
        rebuildResults(false);
    };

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

    /** 传进来的应是「可搜索」的站点全集；面板里勾掉的站点自动从 chips 行消失。 */
    public SourceSearchDialog sites(List<Site> sites) {
        this.sites.clear();
        if (sites != null) this.sites.addAll(sites);
        rebuildSites();
        return this;
    }

    public SourceSearchDialog filter(String filter) {
        this.committedFilter = filter == null ? "" : filter;
        this.siteFilter = this.committedFilter;
        return this;
    }

    public String filter() {
        return committedFilter;
    }

    public SourceSearchDialog listener(Listener listener) {
        this.listener = listener;
        return this;
    }

    public void show() {
        dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_source);
        // 261124：点弹窗外空白处直接关掉
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            // 5569 的弹窗不压暗、无动画
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setWindowAnimations(0);
            window.setGravity(Gravity.CENTER);
            DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            // 261124 f63 的真实算法：宽 = 屏宽 0.82；高 = min(360dp, 屏高dp * 0.65)
            int width = Math.round(metrics.widthPixels * 0.82f);
            int heightDp = Math.min(360, Math.round(metrics.heightPixels / metrics.density * 0.65f));
            window.setLayout(width, ResUtil.dp2px(heightDp));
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

        // 261124 f63.b0()：结果区只有 1 行、行高 WRAP_CONTENT、间距 16dp、无 item 动画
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

        // 261124 r53(chips)：chips 行按下 → 直接进下方结果卡片（当前 chip 的站点即为提交站点）
        siteRecycler.setOnKeyInterceptListener(event -> {
            if (event.getAction() != android.view.KeyEvent.ACTION_DOWN) return false;
            if (event.getKeyCode() != android.view.KeyEvent.KEYCODE_DPAD_DOWN) return false;
            if (resultAdapter.size() == 0) return false;
            String key = chipKeyAt(siteRecycler.getSelectedPosition());
            if (TextUtils.isEmpty(key)) return false;
            commit(key);
            return true;
        });

        // 261124 r53(results)：结果区按上 → 回到「这张卡所属站点」的 chip 上聚焦（不是小房子）
        recycler.setOnKeyInterceptListener(event -> {
            if (event.getAction() != android.view.KeyEvent.ACTION_DOWN) return false;
            if (event.getKeyCode() != android.view.KeyEvent.KEYCODE_DPAD_UP) return false;
            return focusChipOfCurrentCard();
        });

        // 小房子 = 站点面板（261124 f63 的 A0.j + rw2）
        homeBtn.setOnClickListener(v -> showSitePanel());

        rebuildSites();
        rebuildResults(false);
        updateProgress();
        dialog.setOnDismissListener(d -> {
            if (suppressDismiss) {
                suppressDismiss = false;
                return;
            }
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
        // 打开时焦点落在第一枚 chip 上（此时即按该站点预览，与参考版一致）
        focusFirstChip();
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
        if (dialog != null) {
            suppressDismiss = true;
            dialog.dismiss();
        }
        dialog = null;
    }

    public void addAll(List<Vod> items) {
        if (items == null || items.isEmpty()) return;
        all.addAll(items);
        if (recycler == null) return;
        // 增量追加，避免每来一批就 clear 重建（重建会让海报闪一下、焦点跳）
        for (Vod vod : items) if (match(vod)) resultAdapter.add(vod);
        // 新站点有结果了 → chips 跟着长出来（没结果的站点不出现）
        refreshChips();
        updateProgress();
    }

    public void setProgress(int current, int total, boolean finished) {
        this.progressCurrent = Math.max(0, current);
        this.progressTotal = Math.max(0, total);
        this.finished = finished || this.progressCurrent >= this.progressTotal;
        updateProgress();
    }

    /** 站点集合变了要重搜：把结果与进度清空（宿主的静态快照也一起清）。 */
    public void restart() {
        all.clear();
        shownSites.clear();
        chipFocusStarted = true;
        if (resultAdapter != null) resultAdapter.clear();
        if (siteAdapter != null) siteAdapter.clear();
        firstFocused = false;
        progressCurrent = 0;
        progressTotal = 0;
        finished = false;
        updateProgress();
        updateEmpty();
    }

    private boolean match(Vod vod) {
        return TextUtils.isEmpty(siteFilter) || TextUtils.equals(siteFilter, vod.getSiteKey());
    }

    private List<Site> enabledSites() {
        List<Site> list = new ArrayList<>();
        for (Site site : sites) if (SearchSiteDialog.isEnabled(site.getKey())) list.add(site);
        return list;
    }

    /** 261124：chips 只列「搜到了结果」的站点，没资源的站点不出现。 */
    private List<Site> visibleSites() {
        List<Site> list = new ArrayList<>();
        for (Site site : enabledSites()) if (hasResult(site.getKey())) list.add(site);
        return list;
    }

    private boolean hasResult(String key) {
        if (TextUtils.isEmpty(key)) return false;
        for (Vod vod : all) if (TextUtils.equals(key, vod.getSiteKey())) return true;
        return false;
    }

    private void rebuildSites() {
        if (siteAdapter == null) return;
        refreshChips();
        // 只在「该站点被面板勾掉」时才回退到全部；结果还没到时不能因为 chips 为空就把已提交的站点清掉
        if (!TextUtils.isEmpty(siteFilter) && !SearchSiteDialog.isEnabled(siteFilter)) {
            siteFilter = "";
            committedFilter = "";
        }
        if (siteLayout != null) siteLayout.setVisibility(sites.isEmpty() ? View.INVISIBLE : View.VISIBLE);
    }

    /**
     * 按「有结果的站点」重建 chips；结构没变就不动，避免每来一批结果就重建导致焦点跳。
     * 重建时按 key 记住当前 chip，焦点在 chips 行上就还给它。
     */
    private void refreshChips() {
        if (siteAdapter == null || siteRecycler == null) return;
        List<Site> visible = visibleSites();
        if (sameKeys(shownSites, visible)) return;
        String keepKey = chipKeyAt(siteRecycler.getSelectedPosition());
        if (TextUtils.isEmpty(keepKey)) keepKey = committedFilter;
        boolean hadFocus = siteRecycler.hasFocus();
        shownSites.clear();
        shownSites.addAll(visible);
        siteAdapter.clear();
        for (Site site : shownSites) siteAdapter.add(site);
        int idx = indexOfKey(shownSites, keepKey);
        if (idx < 0) idx = 0;
        final int pos = idx;
        siteRecycler.setSelectedPosition(pos);
        if (hadFocus) {
            siteRecycler.post(() -> focusChip(pos));
        } else if (!chipFocusStarted && shownSites.size() > 0 && TextUtils.isEmpty(committedFilter)) {
            // 弹窗刚打开、第一批量结果到了：焦点落在第一枚 chip 上（与参考版一致）；
            // 恢复弹窗（已有提交站点）时不抢焦点，交给 select() 还原到结果卡
            chipFocusStarted = true;
            siteRecycler.post(() -> focusChip(0));
        }
    }

    private boolean sameKeys(List<Site> a, List<Site> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!TextUtils.equals(a.get(i).getKey(), b.get(i).getKey())) return false;
        return true;
    }

    private int indexOfKey(List<Site> list, String key) {
        if (TextUtils.isEmpty(key)) return -1;
        for (int i = 0; i < list.size(); i++) if (TextUtils.equals(key, list.get(i).getKey())) return i;
        return -1;
    }

    private String chipKeyAt(int pos) {
        if (pos < 0 || pos >= shownSites.size()) return "";
        return shownSites.get(pos).getKey();
    }

    private void focusChip(int pos) {
        if (siteRecycler == null) return;
        siteRecycler.setSelectedPosition(Math.max(0, pos));
        androidx.recyclerview.widget.RecyclerView.ViewHolder holder = siteRecycler.findViewHolderForAdapterPosition(Math.max(0, pos));
        if (holder != null) holder.itemView.requestFocus();
        else siteRecycler.requestFocus();
    }

    /** 结果区按上：聚焦「当前这张卡所属站点」的 chip；找不到站点就回小房子。 */
    private boolean focusChipOfCurrentCard() {
        int pos = recycler.getSelectedPosition();
        String key = "";
        if (pos >= 0 && pos < resultAdapter.size()) {
            Object object = resultAdapter.get(pos);
            if (object instanceof Vod) key = ((Vod) object).getSiteKey();
        }
        int idx = indexOfKey(shownSites, key);
        if (idx < 0) {
            homeBtn.requestFocus();
            return true;
        }
        final int index = idx;
        siteRecycler.post(() -> focusChip(index));
        return true;
    }

    /** 结果按当前站点过滤后重画；onlyCommit 时把焦点送到第一张卡。 */
    private void rebuildResults(boolean commit) {
        if (recycler == null) return;
        resultAdapter.clear();
        for (Vod vod : all) if (match(vod)) resultAdapter.add(vod);
        final int size = resultAdapter.size();
        if (size > 0) {
            recycler.post(() -> {
                if (commit) {
                    recycler.setSelectedPosition(0);
                    recycler.requestFocus();
                } else {
                    int sel = recycler.getSelectedPosition();
                    recycler.setSelectedPosition(Math.min(Math.max(0, sel), size - 1));
                }
            });
        }
        updateEmpty();
    }

    private void focusFirstChip() {
        if (siteRecycler == null) return;
        siteRecycler.post(() -> {
            if (shownSites.size() > 0) {
                focusChip(0);
            } else {
                homeBtn.requestFocus();
            }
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
        String count = context.getString(R.string.source_search_count, all.size(), shownSites.size(), progressCurrent, progressTotal);
        resultCount.setText(count);
        progress.setVisibility(finished || resultAdapter.size() > 0 ? View.GONE : View.VISIBLE);
        updateEmpty();
    }

    private void showSitePanel() {
        if (sites.isEmpty()) return;
        final boolean[] changed = {false};
        SearchSiteDialog.create(context).sites(sites).listener(() -> {
            changed[0] = true;
            rebuildSites();
            rebuildResults(false);
            updateProgress();
        }).onDismiss(() -> {
            // 面板关掉才真的重搜一次（面板里连续勾选不逐次打网络）
            if (changed[0] && listener != null) listener.onSitesChanged(enabledSites());
            if (homeBtn != null) homeBtn.requestFocus();
        }).show();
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
            // 1920 屏、7 列 → 233×349px；名字、备注胶囊都不超出卡宽
            int cardW = cardWidth();
            int cardH = (int) (cardW * 1.5f);
            ViewGroup.LayoutParams imageParams = binding.image.getLayoutParams();
            if (imageParams.width != cardW || imageParams.height != cardH) {
                imageParams.width = cardW;
                imageParams.height = cardH;
                binding.image.setLayoutParams(imageParams);
            }
            if (binding.name.getMaxWidth() != cardW) binding.name.setMaxWidth(cardW);
            binding.remark.setMaxWidth(Math.max(0, cardW - ResUtil.dp2px(8)));
            ImgUtil.load(vod.getName(), vod.getPic(), binding.image, true);

            // 261124 pr3.i(recycler, 1.08f)：对焦卡放大 1.08（中心为轴 / 150ms）
            View root = binding.getRoot();
            scale(root, root.hasFocus() ? 1.08f : 1f, false);
            root.setOnFocusChangeListener((v, hasFocus) -> scale(v, hasFocus ? 1.08f : 1f, true));

            // 关键：不 dismiss，进详情返回后弹窗和焦点都保留（261124 f63.j(Vod) 的做法）
            root.setOnClickListener(v -> {
                if (listener != null) listener.onItemClick(vod);
            });
        }

        @Override
        public void onUnbindViewHolder(@NonNull ViewHolder holder) {
            ItemSourceSearchBinding binding = (ItemSourceSearchBinding) holder.view.getTag();
            if (binding != null) {
                binding.image.setImageDrawable(null);
                binding.getRoot().setOnFocusChangeListener(null);
            }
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
            // 提交过的 chip 才显示红描边（对焦中显示实心红，由 selector 的 focused 态决定）
            chip.setSelected(TextUtils.equals(site.getKey(), committedFilter));
            // 261124 f33 / pr3.i(recycler, 1.08f)：chip 对焦放大 1.08
            boolean big = chip.hasFocus() || chip.isSelected();
            scale(chip, big ? 1.08f : 1f, false);
            chip.setOnFocusChangeListener((v, hasFocus) -> {
                scale(v, hasFocus || v.isSelected() ? 1.08f : 1f, true);
                if (hasFocus) {
                    // 焦点即预览：结果立刻按该站点过滤，焦点不动
                    if (!TextUtils.equals(siteFilter, site.getKey())) {
                        siteFilter = site.getKey();
                        rebuildResults(false);
                    }
                } else {
                    // 离开 chips 行则回滚到已提交的站点
                    siteRecycler.removeCallbacks(rollback);
                    siteRecycler.postDelayed(rollback, 60);
                }
            });
            // 按确定才提交，并把焦点送到结果第一张卡
            chip.setOnClickListener(v -> commit(site.getKey()));
        }

        @Override
        public void onUnbindViewHolder(@NonNull ViewHolder holder) {
            holder.view.setOnFocusChangeListener(null);
        }
    }

    private void commit(String key) {
        siteFilter = key == null ? "" : key;
        committedFilter = siteFilter;
        chipFocusStarted = true;
        rebuildResults(true);
        // chips 重新绑定一次，让「已提交」的描边态立刻反映出来
        if (siteAdapter != null) siteAdapter.notifyArrayItemRangeChanged(0, siteAdapter.size());
    }
}
