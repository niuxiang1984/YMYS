package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.ImageSpan;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.ActivityKeepBinding;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.model.SearchProgress;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.theme.WebHtvAlertDialogBuilder;
import com.fongmi.android.tv.ui.adapter.KeepAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.custom.KeepAxisLayout;
import com.fongmi.android.tv.ui.custom.KeepDotDrawable;
import com.fongmi.android.tv.ui.dialog.SourceSearchDialog;
import com.fongmi.android.tv.ui.dialog.TmdbMatchDialog;
import com.fongmi.android.tv.utils.HeroArtworkResolver;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.SeasonCalendar;
import com.fongmi.android.tv.utils.TmdbManualMatch;
import com.fongmi.android.tv.utils.TmdbImageSelector;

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
    private static final String TAB_MOVIE = "movie";
    private static final String TAB_ENDED = "ended";
    private static final String TAB_SERIES = "series";
    /** 红点所在项的文字放大倍数（261124 没有，用户指定要跟着放大一点）。 */
    private static final float TAB_SCALE = 1.12f;

    private ActivityKeepBinding mBinding;
    private KeepAdapter mAdapter;
    private final HeroArtworkResolver mResolver = new HeroArtworkResolver();
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    /** 全部收藏（按剧名去重后的第一部）。 */
    private final List<Keep> mAll = new ArrayList<>();
    /** 剧名 → 这部剧的收藏条目（不同站点各一条，对齐 261124 的站点行多站点切换）。 */
    private final Map<String, List<Keep>> mSiteKeeps = new LinkedHashMap<>();
    private String mSelectedTab = "";
    private String mHeroKey = "";
    private String mHeroSiteName = "";
    private int mHeroPosition = RecyclerView.NO_POSITION;
    private HeroArtworkResolver.HeroInfo mHeroInfo;
    private boolean mDeleteMode;
    private SiteViewModel mSearchViewModel;
    private SourceSearchDialog mSourceDialog;
    private String mSourceKeyword = "";
    private boolean mSourceVisible;
    /** 长按站点胶囊后进入「删除预备」的那一枚（key），再点一下才真删。 */
    private String mPendingSiteKey;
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
        setSearchViewModel();
        getKeep();
        focusInitialTab();
    }

    /** 进页默认焦点：追剧日历的当前选中项（261124 同款，卡片行要靠 DOWN 进）。 */
    private void focusInitialTab() {
        // 列表是异步 diff 的，showContent 之后系统可能把焦点塞给卡片行，稍等再落一次
        mBinding.dateBar.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (isInCardRow()) return;
            View tab = findTabView(mSelectedTab);
            if (tab != null) tab.requestFocus();
        }, 300);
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

    /**
     * 没有焦点时补一个默认焦点：与 261124 一致，落在追剧日历的当前选中项上（不是卡片第一张），
     * 日历整体不可聚焦时才退到卡片行。
     */
    private void focusFirstIfIdle() {
        mBinding.keepRecycler.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (getCurrentFocus() != null) return;
            View tab = findTabView(mSelectedTab);
            if (tab != null && tab.requestFocus()) return;
            if (mBinding.keepRecycler.getChildCount() == 0) return;
            View first = mBinding.keepRecycler.getChildAt(0);
            if (first != null) first.requestFocus();
        });
    }

    /** 列表清空 / 卡片行不可用时，把焦点交还追剧日历。 */
    private void focusSelectedTab() {
        mBinding.dateBar.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            View tab = findTabView(mSelectedTab);
            if (tab != null) tab.requestFocus();
        });
    }

    private View findTabView(String key) {
        if (TextUtils.isEmpty(key)) return null;
        for (int i = 0; i < mBinding.dateBar.getChildCount(); i++) {
            View child = mBinding.dateBar.getChildAt(i);
            if (child != null && key.equals(String.valueOf(child.getTag()))) return child;
        }
        return null;
    }

    // ---------------- 数据 ----------------

    private void getKeep() {
        mAll.clear();
        mSiteKeeps.clear();
        Map<String, Keep> unique = new LinkedHashMap<>();
        for (Keep item : Keep.getVod()) {
            if (item == null || TextUtils.isEmpty(item.getVodName())) continue;
            if (!unique.containsKey(item.getVodName())) unique.put(item.getVodName(), item);
            // 同一部剧可能在多个站点都收藏过：站点行要把它们都摆出来，点哪枚就用哪个站点打开
            mSiteKeeps.computeIfAbsent(item.getVodName(), k -> new ArrayList<>()).add(item);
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

    /**
     * 顶部追剧日历，节点集合照搬 261124 的 I2()：有电影收藏才有「电影」、有已完结才有「完结剧」、
     * 有在更才有「追更」，再加上今天与之后三天，最多 7 个位置；一类都没有的日子节点才置灰。
     */
    private void buildDateBar() {
        // 重建会把正在聚焦的 tab 一起删掉，先记住它，重建后还回去（否则焦点掉到屏幕外）
        String focusedKey = null;
        for (int i = 0; i < mBinding.dateBar.getChildCount(); i++) {
            View child = mBinding.dateBar.getChildAt(i);
            if (child != null && child.hasFocus()) focusedKey = String.valueOf(child.getTag());
        }
        mBinding.dateAxis.reset();
        mBinding.dateBar.removeAllViews();
        boolean hasMovie = false;
        boolean hasEnded = false;
        boolean hasSeries = false;
        for (Keep keep : mAll) {
            String name = keep.getVodName();
            if (SeasonCalendar.isMovie(name)) hasMovie = true;
            else if (SeasonCalendar.isEnded(name)) hasEnded = true;
            else if (SeasonCalendar.isSeries(name)) hasSeries = true;
        }
        List<Tab> tabs = new ArrayList<>();
        if (hasMovie) tabs.add(new Tab(TAB_MOVIE, "电影", true));
        if (hasEnded) tabs.add(new Tab(TAB_ENDED, "完结剧", true));
        if (hasSeries) tabs.add(new Tab(TAB_SERIES, "追更", true));
        for (int i = 0; i < 4; i++) {
            String key = dateKey(i);
            String label = i == 0 ? "今天" : key.substring(5);
            // 有排期的日子才可点；「今天」在还没有日历数据时兜住全部追剧
            boolean enabled = !SeasonCalendar.get(key).isEmpty() || (i == 0 && !mAll.isEmpty());
            tabs.add(new Tab(key, label, enabled));
        }
        for (Tab tab : tabs) addTabView(tab);
        refreshTabStyles();
        if (focusedKey != null) {
            View restore = findTabView(focusedKey);
            if (restore != null) restore.post(() -> {
                if (getCurrentFocus() == null) restore.requestFocus();
            });
        }
    }

    /**
     * 一个日历节点：13sp 粗体文字 + 11dp 圆点（261124 是 7dp，用户要求大一半）。
     * 文字框 15dp、点距文字 4dp，整项正好 30dp，线从圆点中线穿过。
     */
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
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setSingleLine(true);
        text.setIncludeFontPadding(false);
        text.setGravity(Gravity.CENTER);
        text.setShadowLayer(8f, 0f, 1f, 0xAA000000);
        item.addView(text, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ResUtil.dp2px(15)));

        View dot = new View(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(ResUtil.dp2px(11), ResUtil.dp2px(11));
        dotLp.topMargin = ResUtil.dp2px(4);
        dot.setLayoutParams(dotLp);
        dot.setBackground(new KeepDotDrawable());
        item.addView(dot);

        if (tab.enabled) {
            // 261124 的日期条是「焦点即选中」：左右移动就切日期、刷新列表与红点，不用再按 OK
            item.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus && !keyEquals(tab.key)) applyTab(tab.key);
                else refreshTabStyles();
            });
            item.setOnClickListener(v -> {
                if (!keyEquals(tab.key)) applyTab(tab.key);
                refreshTabStyles();
            });
        }
        mBinding.dateBar.addView(item);
    }

    private boolean keyEquals(String key) {
        return key != null && key.equals(mSelectedTab);
    }

    /**
     * 文字三态亮度 + 圆点四态（照 261124 的 C2 / eq3）：禁用置灰并打斜杠、焦点实心红点、
     * 选中未聚焦红环、其余空心白圈；红点落在哪一项，那一项文字放大到 1.12 倍。
     */
    private void refreshTabStyles() {
        int focusedIndex = -1;
        int selectedIndex = -1;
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
            text.setTypeface(Typeface.DEFAULT_BOLD);
            float scale = selected ? TAB_SCALE : 1f;
            if (text.getScaleX() != scale) {
                text.animate().scaleX(scale).scaleY(scale)
                        .setDuration(150).setInterpolator(new DecelerateInterpolator()).start();
            }
            int state;
            if (!enabled) state = KeepDotDrawable.DISABLED;
            else if (focused) state = KeepDotDrawable.FOCUSED;
            else if (selected) state = KeepDotDrawable.SELECTED;
            else state = KeepDotDrawable.IDLE;
            Drawable background = dot.getBackground();
            if (background instanceof KeepDotDrawable drawable) drawable.setState(state);
            dot.setAlpha(1f);
            if (focused) focusedIndex = i;
            else if (selected) selectedIndex = i;
        }
        final int target = focusedIndex >= 0 ? focusedIndex : selectedIndex;
        // 节点刚重建时还没量到宽度，等一帧再落红点，否则线会画在 0 处
        mBinding.dateAxis.post(() -> mBinding.dateAxis.setFocusIndex(target));
    }

    private void applyTab(String key) {
        mSelectedTab = key;
        List<Keep> items;
        if (TAB_MOVIE.equals(key)) items = filterMovies();
        else if (TAB_ENDED.equals(key)) items = filterByState(true);
        else if (TAB_SERIES.equals(key)) items = filterByState(false);
        else items = filterByDate(key);
        mAdapter.setItems(items);
        refreshTabStyles();
        if (items.isEmpty()) {
            mHeroPosition = RecyclerView.NO_POSITION;
            mHeroKey = "";
            focusSelectedTab();
            return;
        }
        // 切日期后 hero 跟着这个日期的第一部走（261124 同款：换日期 hero/meta 立即刷新）
        if (!isInCardRow()) {
            mBinding.keepRecycler.scrollToPosition(0);
            updateHero(items.get(0), 0);
        } else {
            refreshHeroMeta();
        }
    }

    /** 只重算 meta 文本（切日期时集数尾巴要变，剧照/logo 不动）。 */
    private void refreshHeroMeta() {
        if (mBinding == null) return;
        if (mHeroPosition == RecyclerView.NO_POSITION || mAdapter.getItemCount() == 0) return;
        int position = Math.min(mHeroPosition, mAdapter.getItemCount() - 1);
        mBinding.heroMetaText.setText(buildMeta(mAdapter.getItem(position), mHeroInfo));
    }

    /** 完结剧（ended=true，电影另起「电影」节点所以这里排掉）/ 追更（还在更新）两个入口的筛选。 */
    private List<Keep> filterByState(boolean ended) {
        List<Keep> items = new ArrayList<>();
        for (Keep keep : mAll) {
            String name = keep.getVodName();
            boolean value = ended
                    ? SeasonCalendar.isEnded(name) && !SeasonCalendar.isMovie(name)
                    : SeasonCalendar.isSeries(name);
            if (value) items.add(keep);
        }
        return items;
    }

    /** 「电影」入口：TMDB 上不是 tv 的收藏（261124 的 c0 同一含义）。 */
    private List<Keep> filterMovies() {
        List<Keep> items = new ArrayList<>();
        for (Keep keep : mAll) if (SeasonCalendar.isMovie(keep.getVodName())) items.add(keep);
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
        mHeroInfo = null;
        hidePosterCard();
        TmdbItem manual = TmdbManualMatch.find(item.getSiteKey(), item.getVodId(), item.getVodName());
        if (!mBinding.heroBg.hasArtwork()) showPosterCard(item, TmdbManualMatch.posterOf(manual));
        fillSiteRow(item);
        mBinding.heroNameText.setText(item.getVodName());
        mBinding.heroNameText.setVisibility(View.VISIBLE);
        mBinding.heroLogoImg.setVisibility(View.GONE);
        mBinding.heroMetaText.setText(buildMeta(item, null));
        mBinding.heroMetaText.setVisibility(View.VISIBLE);
        mBinding.heroDescText.setVisibility(View.INVISIBLE);
        // 手动选过 TMDB 候选的收藏，hero 一律按那条候选画；按剧名自动匹配会覆盖用户的选择
        if (manual != null) {
            mResolver.resolve(manual, item.getVodName(), info -> {
                if (isFinishing() || isDestroyed() || !key.equals(mHeroKey)) return;
                applyHero(item, info);
            });
            return;
        }
        mResolver.resolve(item.getVodName(), 0, info -> {
            if (isFinishing() || isDestroyed() || !key.equals(mHeroKey)) return;
            applyHero(item, info);
        });
    }

    private void applyHero(Keep item, HeroArtworkResolver.HeroInfo info) {
        if (info == null) return;
        mHeroInfo = info;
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
            applyHeroLogoHeight();
            mBinding.heroLogoImg.setVisibility(View.VISIBLE);
            com.bumptech.glide.Glide.with(this).load(info.logo).dontAnimate()
                    .override(com.bumptech.glide.request.target.Target.SIZE_ORIGINAL, com.bumptech.glide.request.target.Target.SIZE_ORIGINAL)
                    .listener(new com.bumptech.glide.request.RequestListener<android.graphics.drawable.Drawable>() {
                        @Override
                        public boolean onLoadFailed(@androidx.annotation.Nullable com.bumptech.glide.load.engine.GlideException e, Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target, boolean isFirstResource) {
                            showHeroName(item);
                            return false;
                        }

                        @Override
                        public boolean onResourceReady(android.graphics.drawable.Drawable resource, Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target, com.bumptech.glide.load.DataSource dataSource, boolean isFirstResource) {
                            return false;
                        }
                    })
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

    /**
     * hero 剧名 logo 的尺寸口径与首页完全一致：高度按屏高 22%、宽度封顶 min(540dp, 屏宽 32%)，
     * 这样横版长 logo 不会在收藏页被撑成一条横贯半屏的长条（原来 XML 里固定 72dp 高、宽度 wrap）。
     */
    private void applyHeroLogoHeight() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int height = Math.round(dm.heightPixels * 0.22f);
        int maxWidth = Math.min(ResUtil.dp2px(540), Math.round(dm.widthPixels * 0.32f));
        ViewGroup.LayoutParams params = mBinding.heroLogoImg.getLayoutParams();
        mBinding.heroLogoImg.setMaxWidth(maxWidth);
        if (params.height == height && params.width == ViewGroup.LayoutParams.WRAP_CONTENT) return;
        params.height = height;
        params.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        mBinding.heroLogoImg.setLayoutParams(params);
    }

    /**
     * 站点胶囊行：这部剧收藏过的每个站点一枚胶囊。
     *
     * <p>与 261124 的站点行（HorizontalGridView）一致：胶囊可聚焦、可左右选，
     * OK 就用这个站点打开；MENU 进删除态后 OK 删掉这个站点的收藏。
     */
    private void fillSiteRow(Keep item) {
        if (mBinding == null || item == null) return;
        mHeroSiteName = item.getSiteName();
        LinearLayout bar = mBinding.keepSiteBar;
        List<Keep> keeps = mSiteKeeps.get(item.getVodName());
        if (keeps == null || keeps.isEmpty()) {
            keeps = new ArrayList<>();
            keeps.add(item);
        }
        // 同一站点只留一枚胶囊（不同 cid 下收藏同一部剧时 DB 里会有多条，视觉上不该重复）
        Map<String, Keep> dedupe = new LinkedHashMap<>();
        for (Keep keep : keeps) dedupe.putIfAbsent(keep.getKey(), keep);
        List<Keep> targets = new ArrayList<>(dedupe.values());
        // 按目标数量裁/建，不整行 removeAllViews（避免刚 add 的 chip 在同帧里显示两份）
        while (bar.getChildCount() > targets.size()) bar.removeViewAt(bar.getChildCount() - 1);
        while (bar.getChildCount() < targets.size()) {
            TextView chip = new TextView(this);
            chip.setTag(Integer.valueOf(0));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ResUtil.dp2px(24));
            lp.rightMargin = ResUtil.dp2px(8);
            bar.addView(chip, lp);
        }
        for (int i = 0; i < targets.size(); i++) {
            Keep keep = targets.get(i);
            TextView chip = (TextView) bar.getChildAt(i);
            chip.setTag(keep);
            chip.setText(TextUtils.isEmpty(keep.getSiteName()) ? "默认" : keep.getSiteName());
            chip.setTextSize(12);
            chip.setSingleLine(true);
            chip.setGravity(Gravity.CENTER);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setMaxWidth(ResUtil.dp2px(200));
            chip.setPadding(ResUtil.dp2px(12), 0, ResUtil.dp2px(12), 0);
            chip.setFocusable(true);
            chip.setFocusableInTouchMode(true);
            chip.setOnFocusChangeListener((v, hasFocus) -> {
                if (!hasFocus) mPendingSiteKey = null;   // 焦点移开就撤销删除预备
                styleSiteChip((TextView) v);
            });
            // 261124 同款：长按站点 → 前面冒垃圾桶，再点一下才真删；短按 = 用这个站点进详情
            chip.setOnLongClickListener(v -> {
                mPendingSiteKey = keep.getKey();
                styleSiteChip((TextView) v);
                return true;
            });
            chip.setOnClickListener(v -> {
                if (mDeleteMode || TextUtils.equals(keep.getKey(), mPendingSiteKey)) {
                    mPendingSiteKey = null;
                    deleteSite(keep);
                } else {
                    openKeep(keep);
                }
            });
            styleSiteChip(chip);
        }
    }

    /** 站点胶囊：删除态/删除预备（红描边+垃圾桶）、聚焦（白实心黑字）、常态（当前站点更亮）。 */
    private void styleSiteChip(TextView chip) {
        Object tag = chip.getTag();
        Keep keep = tag instanceof Keep ? (Keep) tag : null;
        boolean pending = keep != null && TextUtils.equals(keep.getKey(), mPendingSiteKey);
        if (mDeleteMode || pending) {
            boolean focused = chip.hasFocus();
            chip.setBackgroundResource(focused ? R.drawable.bg_keep_site_chip_focus : R.drawable.bg_keep_site_chip_del);
            chip.setTextColor(focused ? 0xFFF04438 : 0xB3F04438);
            Drawable icon = ContextCompat.getDrawable(this, R.drawable.ic_vod_delete);
            if (icon != null) {
                int size = ResUtil.dp2px(13);
                icon.setBounds(0, 0, size, size);
                icon.setTint(focused ? 0xFFF04438 : 0xB3F04438);
                chip.setCompoundDrawablePadding(ResUtil.dp2px(4));
                chip.setCompoundDrawables(icon, null, null, null);
            }
        } else {
            chip.setCompoundDrawables(null, null, null, null);
            if (chip.hasFocus()) {
                chip.setBackgroundResource(R.drawable.bg_keep_site_chip_focus);
                chip.setTextColor(0xFF101014);
            } else {
                boolean current = keep != null && TextUtils.equals(keep.getSiteName(), mHeroSiteName);
                chip.setBackgroundResource(R.drawable.bg_keep_site_chip);
                chip.setTextColor(current ? 0xFFFFFFFF : 0xB3FFFFFF);
            }
        }
    }

    /** 站点删除：只删这一条站点收藏（同剧其他站点保留）。 */
    private void deleteSite(Keep keep) {
        if (keep == null) return;
        mPendingSiteKey = null;
        keep.delete();
        getKeep();
        mBinding.keepSiteBar.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (getCurrentFocus() != null) return;
            if (mBinding.keepSiteBar.getChildCount() > 0 && mBinding.keepSiteBar.getChildAt(0).requestFocus()) return;
            if (mBinding.keepRecycler.getChildCount() > 0) mBinding.keepRecycler.getChildAt(0).requestFocus();
        });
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
        openKeep(item);
    }

    /** 打开一条收藏：优先用它的站点/配置；配置不在当前列表时先切配置（对齐 261124 的 z2）。 */
    private void openKeep(Keep item) {
        if (item == null) return;
        if (TextUtils.isEmpty(item.getSiteKey())) {
            CollectActivity.start(this, item.getVodName());
            return;
        }
        Config config = Config.find(item.getCid());
        if (config == null) CollectActivity.start(this, item.getVodName());
        else if (item.getCid() != VodConfig.getCid()) loadConfig(config, item);
        else DetailActivity.start(this, item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic(), null);
    }

    private void loadConfig(Config config, Keep item) {
        VodConfig.load(config, new Callback() {
            @Override
            public void success() {
                DetailActivity.start(getActivity(), item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic(), null);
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
        if (item == null) return;
        mAll.remove(item);
        List<Keep> keeps = mSiteKeeps.get(item.getVodName());
        if (keeps != null) keeps.remove(item);
        mAdapter.remove(item.delete(), () -> {
            if (mAdapter.getItemCount() == 0) {
                setDeleteMode(false);
                mHeroPosition = RecyclerView.NO_POSITION;
                mHeroKey = "";
                focusSelectedTab();
            } else {
                refreshHeroMeta();
            }
        });
    }

    /**
     * 长按卡片 = 和首页一样弹换源搜索弹窗（261124 的 quick search，不是删除）。
     * 删除走 MENU 键进删除态（卡片显示垃圾桶，点一下即删）。
     */
    @Override
    public boolean onLongClick(Keep item) {
        if (item == null) return false;
        if (mDeleteMode) return true;
        showSourceSearch(item.getVodName());
        return true;
    }

    /** 删除态：卡片行显示垃圾桶遮罩、站点胶囊转红描边；再按 MENU / BACK 退出（对齐 261124）。 */
    private void setDeleteMode(boolean on) {
        mDeleteMode = on;
        mAdapter.setDelete(on);
        refreshSiteChips();
    }

    private void refreshSiteChips() {
        for (int i = 0; i < mBinding.keepSiteBar.getChildCount(); i++) {
            View child = mBinding.keepSiteBar.getChildAt(i);
            if (child instanceof TextView) styleSiteChip((TextView) child);
        }
    }

    // ---------------- 长按卡片：换源搜索弹窗（同首页 SourceSearchDialog） ----------------

    private void setSearchViewModel() {
        mSearchViewModel = new ViewModelProvider(this).get(SiteViewModel.class);
        mSearchViewModel.getSearch().observe(this, this::onSearchResult);
        mSearchViewModel.getSearchProgress().observe(this, this::onSearchProgress);
    }

    private void onSearchResult(Result result) {
        if (result == null) return;
        if (mSourceDialog == null || !mSourceDialog.isShowing()) return;
        mSourceDialog.addAll(result.getList());
    }

    private void onSearchProgress(SearchProgress progress) {
        if (progress == null) return;
        if (mSourceDialog == null || !mSourceDialog.isShowing()) return;
        mSourceDialog.setProgress(progress.current(), progress.total(), progress.finished());
    }

    private void showSourceSearch(String keyword) {
        if (TextUtils.isEmpty(keyword) || isFinishing()) return;
        mSourceKeyword = keyword;
        List<Site> sites = new ArrayList<>();
        for (Site site : VodConfig.get().getSites()) if (site.isSearchable()) sites.add(site);
        if (mSourceDialog != null && mSourceDialog.isShowing()) mSourceDialog.dismiss();
        mSourceDialog = SourceSearchDialog.create(this).keyword(keyword).sites(sites).filter("")
                .listener(sourceListener()).onBack(() -> mSourceVisible = false).onDismiss(() -> mSourceVisible = false);
        mSourceVisible = true;
        mSourceDialog.show();
        if (!sites.isEmpty()) mSearchViewModel.searchContent(sites, keyword, true);
    }

    private SourceSearchDialog.Listener sourceListener() {
        return new SourceSearchDialog.Listener() {
            @Override
            public void onItemClick(Vod item) {
                if (item == null) return;
                if (mSourceDialog != null) mSourceDialog.dismiss();
                String key = TextUtils.isEmpty(item.getSiteKey()) ? VodConfig.get().getHome().getKey() : item.getSiteKey();
                String id = TextUtils.isEmpty(item.getId()) ? item.getName() : item.getId();
                DetailActivity.start(KeepActivity.this, key, id, item.getName(), item.getPic(), item.getRemarks());
            }

            @Override
            public void onSitesChanged(List<Site> enabled) {
                if (enabled == null || enabled.isEmpty() || TextUtils.isEmpty(mSourceKeyword)) return;
                if (mSourceDialog != null) mSourceDialog.restart();
                mSearchViewModel.searchContent(enabled, mSourceKeyword, true);
            }
        };
    }

    // ---------------- 遥控器焦点（对齐 261124 的 dispatchKeyEvent） ----------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            switch (event.getKeyCode()) {
                case KeyEvent.KEYCODE_MENU:
                    setDeleteMode(!mDeleteMode);
                    return true;
                case KeyEvent.KEYCODE_BACK:
                    if (mPendingSiteKey != null) {
                        mPendingSiteKey = null;
                        refreshSiteChips();
                        return true;
                    }
                    if (mDeleteMode) {
                        setDeleteMode(false);
                        return true;
                    }
                    break;
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (isInCardRow() || isInSiteRow()) {
                        if (focusUpFromRows()) return true;
                    }
                    break;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (isInDateBar() || isInSiteRow()) {
                        if (focusCardRow()) return true;
                    } else if (isInCardRow()) {
                        // 与首页/历史同口径：卡片行按下键弹 TMDB 手动匹配，选中后重取 hero
                        if (openTmdbMatch()) return true;
                    }
                    break;
                default:
                    break;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    /** UP：卡片行 → 站点行 → 追剧日历的当前选中项（261124 就是这个回退顺序）。 */
    private boolean focusUpFromRows() {
        if (isInCardRow() && mBinding.keepSiteBar.getChildCount() > 0) {
            View chip = currentSiteChip();
            if (chip != null && chip.requestFocus()) return true;
        }
        View tab = findTabView(mSelectedTab);
        if (tab != null && tab.requestFocus()) return true;
        return mBinding.dateBar.getChildCount() > 0 && mBinding.dateBar.getChildAt(0).requestFocus();
    }

    /** DOWN：日历 / 站点行 → 卡片第一张。 */
    private boolean focusCardRow() {
        if (mAdapter.getItemCount() == 0) return false;
        mBinding.keepRecycler.scrollToPosition(0);
        mBinding.keepRecycler.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (getCurrentFocus() != null && isInCardRow()) return;
            View child = mBinding.keepRecycler.getChildAt(0);
            if (child != null) child.requestFocus();
        });
        return true;
    }

    /** 卡片行按下键：与首页一致，弹 TMDB 手动匹配弹窗，选中候选用它重取 hero。 */
    private boolean openTmdbMatch() {
        int position = mHeroPosition;
        if (position < 0 || position >= mAdapter.getItemCount()) return false;
        Keep item = mAdapter.getItem(position);
        if (item == null || TextUtils.isEmpty(item.getVodName())) return false;
        Vod vod = new Vod();
        vod.setName(item.getVodName());
        vod.setId(item.getVodId());
        vod.setPic(item.getVodPic());
        TmdbMatchDialog.create().vod(vod).listener((v, tmdb, season) -> {
            if (tmdb == null || mBinding == null) return;
            final String key = mHeroKey;
            // 手动选择落盘：切卡片 / 退出重进后 hero 和卡片仍按这条候选走
            TmdbManualMatch.remember(item.getSiteKey(), item.getVodId(), item.getVodName(), tmdb);
            String cardPoster = TmdbManualMatch.posterOf(tmdb);
            // 列表卡片的海报与右上 TMDB 小字都从这条选择派生，立刻重绑这张卡
            int index = mAdapter.getItems().indexOf(item);
            if (index >= 0) mAdapter.notifyItemChanged(index);
            // 选完候选先把这张横版剧照铺上，detail（logo/简介/评分）回来再整体刷新
            String quick = TmdbImageSelector.tierUrl(tmdb.getBackdropUrl(), "w1920");
            if (!TextUtils.isEmpty(quick)) mBinding.heroBg.loadArtwork(quick, this::hidePosterCard, null);
            // 小卡片正显示时立即换成候选的竖版海报，跟大海报一起换
            if (!TextUtils.isEmpty(cardPoster) && mBinding.posterCard.getVisibility() == View.VISIBLE) showPosterCard(item, cardPoster);
            mResolver.resolve(tmdb, item.getVodName(), info -> {
                if (isFinishing() || isDestroyed() || !key.equals(mHeroKey)) return;
                applyHero(item, info);
            });
        }).show(this);
        return true;
    }

    /** 站点行里当前 hero 那枚胶囊；找不到就第一枚。 */
    private View currentSiteChip() {
        View first = null;
        for (int i = 0; i < mBinding.keepSiteBar.getChildCount(); i++) {
            View child = mBinding.keepSiteBar.getChildAt(i);
            if (first == null) first = child;
            if (child.getTag() instanceof Keep keep && TextUtils.equals(keep.getSiteName(), mHeroSiteName)) return child;
        }
        return first;
    }

    private boolean isInCardRow() {
        return isDescendantOf(getCurrentFocus(), mBinding.keepRecycler);
    }

    private boolean isInSiteRow() {
        return isDescendantOf(getCurrentFocus(), mBinding.keepSiteRow);
    }

    private boolean isInDateBar() {
        return isDescendantOf(getCurrentFocus(), mBinding.dateScroll);
    }

    private boolean isDescendantOf(View child, View parent) {
        while (child != null) {
            if (child == parent) return true;
            if (!(child.getParent() instanceof View)) return false;
            child = (View) child.getParent();
        }
        return false;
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
        if (mDeleteMode) {
            setDeleteMode(false);
            return;
        }
        super.onBackInvoked();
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
