package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.ImageSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.databinding.ActivityKeepBinding;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.theme.WebHtvAlertDialogBuilder;
import com.fongmi.android.tv.ui.adapter.KeepAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.utils.HeroArtworkResolver;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.SeasonCalendar;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 收藏 / 追剧（对齐 5.5.6-261124 的 KeepActivity）。
 *
 * <p>页面结构照搬 261124：顶部是「追剧日历」（完结剧 / 追更 / 今天 / 之后三天，红点跟着选中项），
 * 选中某天后列表只留那天有更新的剧；hero 是选中剧的全屏剧照 + logo/剧名 + meta + 简介 + 站点胶囊；
 * 底部只有一行 215dp 的卡片，焦点换卡 hero 跟着换。
 */
public class KeepActivity extends BaseActivity implements KeepAdapter.OnClickListener {

    private static final int POSTER_CARD_DELAY = 600;
    private static final String TAB_ENDED = "ended";
    private static final String TAB_SERIES = "series";

    private ActivityKeepBinding mBinding;
    private KeepAdapter mAdapter;
    private final HeroArtworkResolver mResolver = new HeroArtworkResolver();
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    /** 全部收藏（按剧名去重后的第一部）。 */
    private final List<Keep> mAll = new ArrayList<>();
    /** 剧名 → 收藏过它的站点名（去重，保持插入顺序）。 */
    private final Map<String, List<String>> mSites = new LinkedHashMap<>();
    private String mSelectedTab = "";
    private String mHeroKey = "";
    private int mHeroPosition = RecyclerView.NO_POSITION;
    private Runnable mPosterCardTask;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, KeepActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityKeepBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        setEmptyContent();
        setRecyclerView();
        getKeep();
    }

    private void setEmptyContent() {
        mBinding.progressLayout.setEmptyContent(
                R.string.keep_empty_title,
                R.string.keep_empty_description,
                R.string.keep_empty_action,
                view -> goHome());
    }

    private void goHome() {
        startActivity(new Intent(this, HomeActivity.class).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    private void setRecyclerView() {
        mBinding.keepRecycler.setHasFixedSize(false);
        mBinding.keepRecycler.setItemAnimator(null);
        mBinding.keepRecycler.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        mBinding.keepRecycler.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(android.graphics.Rect outRect, View view, RecyclerView parent, RecyclerView.State state) {
                int position = parent.getChildAdapterPosition(view);
                outRect.left = position <= 0 ? 0 : ResUtil.dp2px(16);
            }
        });
        mBinding.keepRecycler.setAdapter(mAdapter = new KeepAdapter(this));
        mAdapter.setOnCountChanged(count -> {
            mBinding.progressLayout.showContent(true, count);
            if (count > 0) focusFirstIfIdle();
        });
    }

    private void focusFirstIfIdle() {
        mBinding.keepRecycler.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (mBinding.keepRecycler.getChildCount() == 0) return;
            if (mBinding.keepRecycler.hasFocus()) return;
            View first = mBinding.keepRecycler.getChildAt(0);
            if (first != null) first.requestFocus();
        });
    }

    // ---------------- 数据 ----------------

    private void getKeep() {
        mAll.clear();
        mSites.clear();
        Map<String, Keep> unique = new LinkedHashMap<>();
        for (Keep item : Keep.getVod()) {
            if (item == null || TextUtils.isEmpty(item.getVodName())) continue;
            if (!unique.containsKey(item.getVodName())) unique.put(item.getVodName(), item);
            // 同一部剧可能在多个站点都收藏过：站点行要把它们都摆出来
            String site = item.getSiteName();
            if (TextUtils.isEmpty(site)) continue;
            List<String> sites = mSites.computeIfAbsent(item.getVodName(), k -> new ArrayList<>());
            if (!sites.contains(site)) sites.add(site);
        }
        mAll.addAll(unique.values());
        buildDateBar();
        applyTab(TextUtils.isEmpty(mSelectedTab) ? dateKey(0) : mSelectedTab);
        SeasonCalendar.refresh(mAll, this::onCalendarRefreshed);
    }

    /** TMDB 排期表补完：日期条的可用状态与 hero meta 的集数尾巴都要重算一遍。 */
    private void onCalendarRefreshed() {
        if (isFinishing() || isDestroyed() || mBinding == null) return;
        buildDateBar();
        applyTab(TextUtils.isEmpty(mSelectedTab) ? dateKey(0) : mSelectedTab);
        focusFirstIfIdle();
    }

    /** 顶部追剧日历：完结剧 / 追更 / 今天 / +1 / +2 / +3。 */
    private void buildDateBar() {
        mBinding.dateBar.removeAllViews();
        boolean hasEnded = false;
        boolean hasSeries = false;
        for (Keep keep : mAll) {
            if (SeasonCalendar.isEnded(keep.getVodName())) hasEnded = true;
            else if (SeasonCalendar.isSeries(keep.getVodName())) hasSeries = true;
        }
        List<Tab> tabs = new ArrayList<>();
        tabs.add(new Tab(TAB_ENDED, "完结剧", hasEnded));
        tabs.add(new Tab(TAB_SERIES, "追更", hasSeries));
        for (int i = 0; i < 4; i++) {
            String key = dateKey(i);
            String label = i == 0 ? "今天" : key.substring(5);
            // 有排期的日子才可点；「今天」在还没有日历数据时兜住全部追剧
            boolean enabled = !SeasonCalendar.get(key).isEmpty() || (i == 0 && !mAll.isEmpty());
            tabs.add(new Tab(key, label, enabled));
        }
        for (Tab tab : tabs) addTabView(tab);
        refreshTabStyles();
    }

    private void addTabView(Tab tab) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        item.setFocusable(tab.enabled);
        item.setFocusableInTouchMode(tab.enabled);
        item.setTag(tab.key);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = ResUtil.dp2px(26);
        item.setLayoutParams(lp);

        TextView text = new TextView(this);
        text.setText(tab.label);
        text.setTextSize(13);
        text.setSingleLine(true);
        text.setIncludeFontPadding(false);
        text.setGravity(Gravity.CENTER);
        text.setShadowLayer(8f, 0f, 1f, 0xAA000000);
        item.addView(text, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ResUtil.dp2px(18)));

        View dot = new View(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(ResUtil.dp2px(7), ResUtil.dp2px(7));
        dotLp.topMargin = ResUtil.dp2px(4);
        dot.setLayoutParams(dotLp);
        item.addView(dot);

        if (tab.enabled) {
            item.setOnFocusChangeListener((v, hasFocus) -> refreshTabStyles());
            item.setOnClickListener(v -> {
                applyTab(tab.key);
                refreshTabStyles();
            });
        }
        mBinding.dateBar.addView(item);
    }

    /** 红点跟着选中项走，文字亮度跟着焦点/禁用走（对齐 261124 的 C2 三态）。 */
    private void refreshTabStyles() {
        for (int i = 0; i < mBinding.dateBar.getChildCount(); i++) {
            View child = mBinding.dateBar.getChildAt(i);
            if (!(child instanceof LinearLayout item) || item.getChildCount() < 2) continue;
            String key = String.valueOf(item.getTag());
            boolean enabled = item.isFocusable();
            boolean selected = key.equals(mSelectedTab);
            boolean focused = item.hasFocus();
            TextView text = (TextView) item.getChildAt(0);
            View dot = item.getChildAt(1);
            int color;
            if (!enabled) color = 0x80FFFFFF;
            else if (focused || selected) color = 0xFFFFFFFF;
            else color = 0xB3FFFFFF;
            text.setTextColor(color);
            dot.setBackgroundResource(selected ? R.drawable.shape_keep_dot_active : R.drawable.shape_keep_dot_ring);
            dot.setAlpha(enabled ? 1f : 0.5f);
        }
    }

    private void applyTab(String key) {
        mSelectedTab = key;
        List<Keep> items;
        if (TAB_ENDED.equals(key)) items = filterByState(true);
        else if (TAB_SERIES.equals(key)) items = filterByState(false);
        else items = filterByDate(key);
        mAdapter.setItems(items);
        refreshTabStyles();
    }

    /** 完结剧（ended=true）/ 追更（还在更新）两个入口的筛选。 */
    private List<Keep> filterByState(boolean ended) {
        List<Keep> items = new ArrayList<>();
        for (Keep keep : mAll) {
            boolean value = ended ? SeasonCalendar.isEnded(keep.getVodName()) : SeasonCalendar.isSeries(keep.getVodName());
            if (value) items.add(keep);
        }
        return items;
    }

    /** 某天有更新的剧；没有日历数据时「今天」兜住全部追剧。 */
    private List<Keep> filterByDate(String date) {
        Set<String> names = SeasonCalendar.get(date);
        List<Keep> items = new ArrayList<>();
        if (names == null || names.isEmpty()) {
            if (date.equals(dateKey(0))) items.addAll(mAll);
            return items;
        }
        for (Keep keep : mAll) if (names.contains(keep.getVodName())) items.add(keep);
        return items;
    }

    private String dateKey(int offset) {
        Calendar calendar = Calendar.getInstance();
        calendar.add(Calendar.DAY_OF_MONTH, offset);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(calendar.getTime());
    }

    // ---------------- hero ----------------

    @Override
    public void onItemFocus(Keep item, int position) {
        updateHero(item, position);
    }

    private void updateHero(Keep item, int position) {
        if (item == null || mBinding == null) return;
        String key = item.getVodName() + "|" + item.getSiteKey() + "|" + position;
        mHeroKey = key;
        mHeroPosition = position;
        hidePosterCard();
        if (!mBinding.heroBg.hasArtwork()) showPosterCard(item, "");
        mBinding.keepSiteBar.post(() -> fillSiteRow(item));
        mBinding.heroNameText.setText(item.getVodName());
        mBinding.heroNameText.setVisibility(View.VISIBLE);
        mBinding.heroLogoImg.setVisibility(View.GONE);
        mBinding.heroMetaText.setText(buildMeta(item, null));
        mBinding.heroMetaText.setVisibility(View.VISIBLE);
        mBinding.heroDescText.setVisibility(View.INVISIBLE);
        mResolver.resolve(item.getVodName(), 0, info -> {
            if (isFinishing() || isDestroyed() || !key.equals(mHeroKey)) return;
            applyHero(item, info);
        });
    }

    private void applyHero(Keep item, HeroArtworkResolver.HeroInfo info) {
        if (info == null) return;
        if (!TextUtils.isEmpty(info.backdrop)) {
            mBinding.heroBg.loadArtwork(info.backdrop, this::hidePosterCard, () -> showPosterCard(item, info.poster));
            schedulePosterCardFallback(item, info);
        } else {
            mBinding.heroBg.loadArtwork("");
            showPosterCard(item, info.poster);
        }
        if (TextUtils.isEmpty(info.logo)) {
            showHeroName(item);
        } else {
            mBinding.heroNameText.setVisibility(View.GONE);
            mBinding.heroLogoImg.setVisibility(View.VISIBLE);
            com.bumptech.glide.Glide.with(this).load(info.logo).dontAnimate()
                    .override(com.bumptech.glide.request.target.Target.SIZE_ORIGINAL, com.bumptech.glide.request.target.Target.SIZE_ORIGINAL)
                    .into(mBinding.heroLogoImg);
        }
        mBinding.heroMetaText.setText(buildMeta(item, info));
        mBinding.heroMetaText.setVisibility(View.VISIBLE);
        String desc = info.overview;
        mBinding.heroDescText.setText(desc);
        mBinding.heroDescText.setVisibility(TextUtils.isEmpty(desc) ? View.INVISIBLE : View.VISIBLE);
    }

    private void showHeroName(Keep item) {
        mBinding.heroLogoImg.setVisibility(View.GONE);
        com.bumptech.glide.Glide.with(this).clear(mBinding.heroLogoImg);
        mBinding.heroNameText.setText(item.getVodName());
        mBinding.heroNameText.setVisibility(View.VISIBLE);
    }

    /** 站点胶囊行：这部剧收藏过的每个站点一枚胶囊，当前站点更亮。 */
    private void fillSiteRow(Keep item) {
        if (mBinding == null || item == null) return;
        LinearLayout bar = mBinding.keepSiteBar;
        bar.removeAllViews();
        List<String> sites = mSites.get(item.getVodName());
        if (sites == null || sites.isEmpty()) {
            if (TextUtils.isEmpty(item.getSiteName())) return;
            sites = new ArrayList<>();
            sites.add(item.getSiteName());
        }
        for (String site : sites) {
            TextView chip = new TextView(this);
            chip.setText(site);
            chip.setTextSize(12);
            chip.setSingleLine(true);
            chip.setGravity(Gravity.CENTER);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setMaxWidth(ResUtil.dp2px(200));
            chip.setBackgroundResource(R.drawable.bg_remark_capsule);
            chip.setTextColor(site.equals(item.getSiteName()) ? 0xFFFFFFFF : 0xB3FFFFFF);
            chip.setPadding(ResUtil.dp2px(12), 0, ResUtil.dp2px(12), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ResUtil.dp2px(24));
            lp.rightMargin = ResUtil.dp2px(8);
            bar.addView(chip, lp);
        }
    }

    private void showPosterCard(Keep item, String tmdbPoster) {        String pic = TextUtils.isEmpty(tmdbPoster) ? item.getVodPic() : tmdbPoster;
        if (TextUtils.isEmpty(pic)) {
            mBinding.posterCard.setVisibility(View.GONE);
            return;
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ResUtil.dp2px(150), ResUtil.dp2px(210), Gravity.END | Gravity.TOP);
        lp.topMargin = ResUtil.dp2px(72);
        lp.rightMargin = ResUtil.dp2px(80);
        mBinding.posterCard.setLayoutParams(lp);
        mBinding.posterCard.setVisibility(View.VISIBLE);
        com.fongmi.android.tv.utils.ImgUtil.load(item.getVodName(), pic, mBinding.posterCardImg);
    }

    private void hidePosterCard() {
        if (mPosterCardTask != null) {
            mHandler.removeCallbacks(mPosterCardTask);
            mPosterCardTask = null;
        }
        if (mBinding != null) mBinding.posterCard.setVisibility(View.GONE);
    }

    private void schedulePosterCardFallback(Keep item, HeroArtworkResolver.HeroInfo info) {
        if (mPosterCardTask != null) {
            mHandler.removeCallbacks(mPosterCardTask);
            mPosterCardTask = null;
        }
        final String key = mHeroKey;
        final String backdrop = info.backdrop;
        mPosterCardTask = () -> {
            mPosterCardTask = null;
            if (mBinding == null || !key.equals(mHeroKey)) return;
            if (mBinding.heroBg.isShowing(backdrop)) return;
            showPosterCard(item, info.poster);
        };
        mHandler.postDelayed(mPosterCardTask, POSTER_CARD_DELAY);
    }

    /** meta：年份 · 集数（更新至X集） · 类型 · TMDB/豆瓣评分 · 选中日期与集数。 */
    private CharSequence buildMeta(Keep item, HeroArtworkResolver.HeroInfo info) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        String year = info != null && !TextUtils.isEmpty(info.date)
                ? info.date.substring(0, Math.min(4, info.date.length())) : "";
        appendPart(sb, year);
        appendPart(sb, info == null ? "" : info.episodesText);
        String type = info == null ? "" : info.genre;
        appendPart(sb, type);
        if (info != null && info.vote > 0) appendScore(sb, R.drawable.ic_tmdb_logo, info.vote);
        if (info != null && info.douban > 0) appendScore(sb, R.drawable.ic_douban_dou, info.douban);
        appendPart(sb, SeasonCalendar.episodesText(mSelectedTab, item.getVodName()));
        return sb;
    }

    private void appendPart(SpannableStringBuilder sb, String value) {
        if (TextUtils.isEmpty(value)) return;
        if (sb.length() > 0) sb.append(" · ");
        sb.append(value.trim());
    }

    private void appendScore(SpannableStringBuilder sb, int res, double value) {
        sb.append(" · ");
        Drawable drawable = ContextCompat.getDrawable(this, res);
        if (drawable != null) {
            int size = ResUtil.dp2px(16);
            drawable.setBounds(0, 0, size, size);
            sb.append(" ", new ImageSpan(drawable, ImageSpan.ALIGN_BOTTOM), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        sb.append(" ").append(String.format(Locale.US, "%.1f", value));
    }

    // ---------------- 交互 ----------------

    @Override
    public void onItemClick(Keep item) {
        Config config = Config.find(item.getCid());
        if (config == null) CollectActivity.start(this, item.getVodName());
        else if (item.getCid() != VodConfig.getCid()) loadConfig(config, item);
        else VideoActivity.start(this, item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic());
    }

    private void loadConfig(Config config, Keep item) {
        VodConfig.load(config, new Callback() {
            @Override
            public void success() {
                VideoActivity.start(getActivity(), item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic());
            }

            @Override
            public void error(String msg) {
                Notify.show(msg);
                mBinding.progressLayout.showError(
                        R.string.error_config_load,
                        msg,
                        R.string.error_retry,
                        view -> {
                            mBinding.progressLayout.showProgress();
                            loadConfig(config, item);
                        });
            }
        });
    }

    @Override
    public void onItemDelete(Keep item, int position) {
        mAdapter.remove(item.delete(), () -> {
            if (mAdapter.getItemCount() == 0) mAdapter.setDelete(false);
            getKeep();
        });
    }

    @Override
    public boolean onLongClick() {
        if (mAdapter.getItemCount() == 0) return false;
        if (mAdapter.isDelete()) {
            onDeleteAll();
            return true;
        }
        mAdapter.setDelete(true);
        return true;
    }

    private void onDeleteAll() {
        new WebHtvAlertDialogBuilder(this)
                .setTitle("删除全部收藏？")
                .setMessage("全部追剧记录将被删除。")
                .setNegativeButton(R.string.dialog_negative, null)
                .setPositiveButton(R.string.dialog_positive, (dialog, which) -> {
                    Keep.deleteAll();
                    mAdapter.setDelete(false);
                    getKeep();
                })
                .show();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        if (event.getType() == RefreshEvent.Type.KEEP) getKeep();
    }

    @Override
    protected void onStop() {
        hidePosterCard();
        super.onStop();
    }

    @Override
    protected void onBackInvoked() {
        if (mAdapter != null && mAdapter.isDelete()) mAdapter.setDelete(false);
        else super.onBackInvoked();
    }

    /** 一个日历节点。 */
    private static final class Tab {

        final String key;
        final String label;
        final boolean enabled;

        Tab(String key, String label, boolean enabled) {
            this.key = key;
            this.label = label;
            this.enabled = enabled;
        }
    }
}
