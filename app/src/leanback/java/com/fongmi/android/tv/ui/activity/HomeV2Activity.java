package com.fongmi.android.tv.ui.activity;

import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.ImageSpan;
import android.util.DisplayMetrics;
import android.view.KeyEvent;
import android.view.Gravity;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.OnChildViewHolderSelectedListener;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.github.catvod.utils.Prefers;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Class;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.model.SearchProgress;
import com.fongmi.android.tv.ui.dialog.SourceSearchDialog;
import com.fongmi.android.tv.bean.Style;
import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.ActivityHomeV2Binding;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.impl.SiteListener;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.ui.adapter.NavMenuAdapter;
import com.fongmi.android.tv.ui.adapter.TypeAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.dialog.ConfigDialog;
import com.fongmi.android.tv.ui.dialog.SiteDrawerDialog;
import com.fongmi.android.tv.ui.dialog.TmdbMatchDialog;
import com.fongmi.android.tv.ui.fragment.HistoryFragment;
import com.fongmi.android.tv.ui.presenter.VodPresenter;
import com.fongmi.android.tv.utils.HeroArtworkResolver;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.TmdbManualMatch;
import com.fongmi.android.tv.utils.TmdbImageSelector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * 261124 形态的首页 V2：全屏 hero 剧照 + 底部 hero 信息 + 分类 chips + 单行 215dp 海报。
 *
 * <p>数据仍走聚合站点的 homeContent（与旧首页同源），hero 底图按当前焦点剧集额外拉一次 TMDB
 * images（<a href="HeroArtworkResolver">HeroArtworkResolver</a>，横版优先）。
 */
public class HomeV2Activity extends BaseActivity implements VodPresenter.OnClickListener, TypeAdapter.OnClickListener, NavMenuAdapter.OnClickListener, SiteListener {

    private static final long HOME_LONG_PRESS = 450;
    /** 选中卡片放大倍数，与 261124 完全一致（1.08f）。 */
    private static final float CARD_SCALE = 1.08f;
    /** 261124 的焦点动画节奏：放大 120ms、收回 150ms，并抬 5f 的 Z 制造浮起感。 */
    private static final long CARD_SCALE_IN_MS = 120;
    private static final long CARD_SCALE_OUT_MS = 150;
    private static final float CARD_SCALE_Z = 5f;
    /** 分类列表分页：一页 20 条，滚到末尾再拉下一页。 */
    private static final int PAGE_SIZE = 20;
    private static final long HOME_DOUBLE_CLICK = 300;
    private static final long HOME_SINGLE_DELAY = 420;
    /** 剧照超过这个时间还没铺上来，就先摆出壁纸 + 竖海报小卡片。 */
    private static final long POSTER_CARD_DELAY = 260;
    private ActivityHomeV2Binding mBinding;
    private SiteViewModel mViewModel;
    private SourceSearchDialog mSourceDialog;
    private ArrayObjectAdapter mAdapter;
    private TypeAdapter mTypeAdapter;
    private NavMenuAdapter mNavMenu;
    private final HeroArtworkResolver mResolver = new HeroArtworkResolver();
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private Runnable mHomeSingleClick;
    private Runnable mHomeLongClick;
    private boolean mHomeLongPressed;
    private long mHomeDownAt;
    private long mLastHomeUp;
    private String mHeroKey = "";
    /** 当前铺在首页 hero 上的那张大图，进搜索页时拿去做模糊背景。 */
    private String mHeroPic = "";
    private boolean mHomeLoaded;
    private boolean mCategoryLoading;
    private int mPage = 1;
    private int mPageCount;
    private boolean mAppending;
    private String mCurrentTypeId = "home";
    private String mPendingTypeId;
    private Runnable mCategoryTask;
    private Runnable mPosterCardTask;
    private Class mPendingClass;
    private int mCategoryRetry;
    /** 快速历史：叠在首页上的历史面板，顶部菜单栏仍归首页。 */
    private boolean mQuickHistory;
    private HistoryFragment mHistoryFragment;
    /** 进程内记住快速历史状态：进别的页面被 MuMu 重建回来时仍停在快速历史。 */
    private static boolean sQuickHistory;
    private static boolean sQuickHistoryBoot;
    /** 设置-海报个性设置-历史常驻：开启则冷启动直接落快速历史。 */
    private static final String KEY_HISTORY_STICKY = "poster_history_sticky";
    /** 小房子 ⇄ 时钟 上下互换的时长（261124 同款 160ms）。 */
    private static final long HOME_ICON_SWAP = 160;
    private final List<Class> mTypes = new ArrayList<>();
    private final List<Vod> mHomeList = new ArrayList<>();
    /** 261124 的 R0：切过的分类结果按 typeId 缓存，切回来直接显示，不再赌站点接口这次能不能返回。 */
    private final HashMap<String, List<Vod>> mTypeCache = new HashMap<>();
    /** 卡片行下键手动匹配过的 TMDB 条目：按剧名记住，切走再切回仍用这条。 */
    private final HashMap<String, TmdbItem> mManualMatches = new HashMap<>();
    /**
     * 搜索弹窗的进程内快照：从弹窗点结果进详情时，MuMu 的双屏 KeepAlive 会把首页 Activity 重建，
     * Dialog 跟着没掉；这里把关键词/已有结果/进度/焦点位置存成静态，重建后原样恢复弹窗。
     */
    private static boolean sSourceVisible;
    private static String sSourceKeyword = "";
    private static final List<Vod> sSourceResults = new ArrayList<>();
    private static int sSourceCurrent;
    private static int sSourceTotal;
    private static boolean sSourceFinished;
    private static int sSourceSelected;
    private static String sSourceFilter = "";

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityHomeV2Binding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mBinding.posterProgress.setVisibility(View.VISIBLE);
        mBinding.posterEmpty.setVisibility(View.GONE);
        setRecycler();
        setNavMenu();
        setViewModel();
        loadConfig();
        mBinding.getRoot().post(this::restoreSourceDialog);
        mBinding.getRoot().post(this::restoreQuickHistory);
    }

    // ---------------- 快速历史（小房子按上键进入 / 时钟再按上键返回） ----------------

    private void enterQuickHistory() {
        if (mQuickHistory) return;
        mQuickHistory = true;
        sQuickHistory = true;
        animateHomeIcon(true);
        if (mHistoryFragment == null) {
            mHistoryFragment = new HistoryFragment();
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.historyPanelContainer, mHistoryFragment)
                    .commitNowAllowingStateLoss();
            mHistoryFragment.setEmbedded(true);
        }
        mBinding.historyPanelContainer.setVisibility(View.VISIBLE);
        mHistoryFragment.onShown();
    }

    /** 退出快速历史：图标换回小房子，焦点回到小房子。也供历史面板的空态按钮调用。 */
    public void exitQuickHistory() {
        if (!mQuickHistory) return;
        mQuickHistory = false;
        sQuickHistory = false;
        animateHomeIcon(false);
        if (mHistoryFragment != null) mHistoryFragment.cancelDelete();
        mBinding.historyPanelContainer.setVisibility(View.GONE);
        mBinding.homeBtn.requestFocus();
    }

    /** 冷启动：历史常驻开启就直接停在快速历史；Activity 被重建则恢复上次的面板状态。 */
    private void restoreQuickHistory() {
        if (sQuickHistory) {
            enterQuickHistory();
            return;
        }
        if (sQuickHistoryBoot) return;
        sQuickHistoryBoot = true;
        if (Prefers.getBoolean(KEY_HISTORY_STICKY, false)) mBinding.getRoot().postDelayed(this::enterQuickHistory, 500);
    }

    /** 小房子里的两个图标上下互换：进历史时钟从下往上顶掉房子，回首页反过来。 */
    private void animateHomeIcon(boolean history) {
        float delta = ResUtil.dp2px(28);
        mBinding.homeBtnHome.animate()
                .translationY(history ? -delta : 0f)
                .setDuration(HOME_ICON_SWAP).start();
        mBinding.homeBtnHistory.animate()
                .translationY(history ? 0f : delta)
                .setDuration(HOME_ICON_SWAP).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从弹窗点结果进详情时首页被 MuMu 双屏重建，回来时把弹窗连同结果和焦点一起还回去
        restoreSourceDialog();
    }

    /** Activity 被系统重建（从弹窗点结果进详情时 MuMu 会重建）后，把搜索弹窗连同结果和焦点一起还回去。 */
    private void restoreSourceDialog() {
        if (!sSourceVisible || TextUtils.isEmpty(sSourceKeyword)) return;
        if (mSourceDialog != null) {
            if (mSourceDialog.isShowing()) return;
            mSourceDialog.dismiss();
        }
        List<Site> sites = new ArrayList<>();
        for (Site site : VodConfig.get().getSites()) if (site.isSearchable()) sites.add(site);
        mSourceDialog = SourceSearchDialog.create(this).keyword(sSourceKeyword).sites(sites).filter(sSourceFilter)
                .listener(sourceListener()).onBack(() -> sSourceVisible = false).onDismiss(() -> sSourceVisible = false);
        mSourceDialog.show();
        mSourceDialog.addAll(sSourceResults);
        mSourceDialog.setProgress(sSourceCurrent, sSourceTotal, sSourceFinished);
        mSourceDialog.select(sSourceSelected);
    }

    /**
     * 搜索弹窗回调：点结果是进详情；站点面板勾选变化则按新的站点集合重搜一遍。
     */
    private SourceSearchDialog.Listener sourceListener() {
        return new SourceSearchDialog.Listener() {
            @Override
            public void onItemClick(Vod item) {
                openSourceDetail(item);
            }

            @Override
            public void onSitesChanged(List<Site> enabled) {
                if (enabled == null || enabled.isEmpty()) return;
                sSourceResults.clear();
                sSourceCurrent = 0;
                sSourceTotal = 0;
                sSourceFinished = false;
                if (mSourceDialog != null) mSourceDialog.restart();
                if (!TextUtils.isEmpty(sSourceKeyword)) mViewModel.searchContent(enabled, sSourceKeyword, true);
            }
        };
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mSourceDialog != null && mSourceDialog.isShowing()) sSourceSelected = mSourceDialog.selected();
    }

    private void setNavMenu() {
        mBinding.navRecycler.setAdapter(mNavMenu = new NavMenuAdapter(this));
        List<NavMenuAdapter.NavItem> items = new ArrayList<>();
        items.add(new NavMenuAdapter.NavItem(getString(R.string.home_live), R.string.home_live, 1));
        items.add(new NavMenuAdapter.NavItem(getString(R.string.home_search), R.string.home_search, 2));
        items.add(new NavMenuAdapter.NavItem(getString(R.string.home_history_button), R.string.home_history_button, 6));
        items.add(new NavMenuAdapter.NavItem(getString(R.string.home_keep), R.string.home_keep, 3));
        items.add(new NavMenuAdapter.NavItem(getString(R.string.home_push), R.string.home_push, 4));
        items.add(new NavMenuAdapter.NavItem(getString(R.string.home_setting), R.string.home_setting, 7));
        mNavMenu.addAll(items);
    }

    @Override
    public void onNavClick(NavMenuAdapter.NavItem item) {
        int action = item.getAction();
        // 快速历史里点菜单项照常跳页，返回时面板还在（不清 mQuickHistory）
        if (action == R.string.home_live) LiveActivity.start(this);
        else if (action == R.string.home_search) SearchActivity.startWithWall(this, mHeroPic);
        else if (action == R.string.home_history_button) HistoryActivity.start(this);
        else if (action == R.string.home_keep) KeepActivity.start(this);
        else if (action == R.string.home_push) PushActivity.start(this);
        else if (action == R.string.home_setting) SettingActivity.start(this);
    }

    /**
     * 快速历史里的按键：上键逐层往回收（历史卡片 → 查看详情 → 时钟 → 回首页），
     * 顶部一律先落到快速历史图标，不走其它菜单项；下键按 时钟 → 查看详情 → 卡片 走。
     */
    private boolean handleQuickHistoryKey(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (getCurrentFocus() == mBinding.homeBtn) {
                exitQuickHistory();
                return true;
            }
            if (mHistoryFragment != null && mHistoryFragment.handleKeyEvent(event)) return true;
            if (mHistoryFragment != null && mHistoryFragment.isResumeFocused()) {
                mBinding.homeBtn.requestFocus();
                return true;
            }
            if (focusInside(mBinding.navRecycler)) {
                mBinding.homeBtn.requestFocus();
                return true;
            }
            mBinding.homeBtn.requestFocus();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (mHistoryFragment != null && mHistoryFragment.handleKeyEvent(event)) return true;
            if (focusInside(mBinding.navRecycler) || getCurrentFocus() == mBinding.homeBtn) {
                if (mHistoryFragment == null || !mHistoryFragment.focusResume()) {
                    if (mHistoryFragment != null) mHistoryFragment.requestListFocus();
                }
                return true;
            }
            return true;
        }
        if (mHistoryFragment != null && mHistoryFragment.handleKeyEvent(event)) return true;
        // 左右键在时钟和顶部菜单之间走，别掉到下面卡片行去
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && getCurrentFocus() == mBinding.homeBtn) {
            focusNavAt(2);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && focusInside(mBinding.navRecycler)) {
            mBinding.homeBtn.requestFocus();
            return true;
        }
        return (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) && handleNavLoop(keyCode);
    }

    @Override
    public void setSite(Site item) {
        if (item == null) return;
        VodConfig.get().setHome(item);
        mHomeLoaded = false;
        mCategoryLoading = false;
        mHeroKey = "";
        mTypeAdapter.addAll(new ArrayList<>());
        requestHome();
    }

    @Override
    protected void initEvent() {
        setHomeButton();
    }

    /**
     * 261124 小房子三动作：点按 = 右侧滑出站点抽屉，长按 = 刷新首页，双击 = 切换接口。
     */
    private void setHomeButton() {
        mHomeSingleClick = () -> SiteDrawerDialog.create().show(this);
        mHomeLongClick = () -> {
            mHomeLongPressed = true;
            mHandler.removeCallbacks(mHomeSingleClick);
            refreshHome();
        };
        mBinding.homeBtn.setOnClickListener(v -> handleHomeTap());
        // 鼠标/触屏长按也走「刷新首页」（遥控长按走下面 key 分支的 repeat 判定）
        mBinding.homeBtn.setOnLongClickListener(v -> {
            if (mHomeLongPressed) return true;
            mHomeLongPressed = true;
            mHandler.removeCallbacks(mHomeSingleClick);
            mHandler.removeCallbacks(mHomeLongClick);
            mLastHomeUp = 0;
            refreshHome();
            return true;
        });
        mBinding.homeBtn.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER && keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) {
                    mHomeLongPressed = false;
                    mHomeDownAt = SystemClock.uptimeMillis();
                    mHandler.removeCallbacks(mHomeLongClick);
                    mHandler.postDelayed(mHomeLongClick, HOME_LONG_PRESS);
                } else if (!mHomeLongPressed) {
                    // 遥控长按会持续补发 repeat，直接判定长按
                    mHandler.removeCallbacks(mHomeLongClick);
                    mHomeLongClick.run();
                }
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_UP) {
                mHandler.removeCallbacks(mHomeLongClick);
                boolean longPress = mHomeLongPressed || SystemClock.uptimeMillis() - mHomeDownAt >= HOME_LONG_PRESS;
                mHomeLongPressed = false;
                if (longPress) {
                    mLastHomeUp = 0; // 长按/刷新后重置双击窗口
                    return true;
                }
                handleHomeTap();
                return true;
            }
            return false;
        });
    }

    /**
     * 小房子的点按：键盘 OK 与鼠标/触屏点击共用。300ms 内点两次算双击（切换接口），
     * 否则延迟 420ms 弹右侧站点抽屉。
     */
    private void handleHomeTap() {
        // 长按结束时系统还会补一次 click，这里吃掉，别又多弹一次面板
        if (mHomeLongPressed) {
            mHomeLongPressed = false;
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - mLastHomeUp <= HOME_DOUBLE_CLICK) {
            mLastHomeUp = 0;
            mHandler.removeCallbacks(mHomeSingleClick);
            ConfigDialog.create().show(this);
        } else {
            mLastHomeUp = now;
            mHandler.removeCallbacks(mHomeSingleClick);
            mHandler.postDelayed(mHomeSingleClick, HOME_SINGLE_DELAY);
        }
    }

    private void refreshHome() {
        mHomeLoaded = false;
        mCategoryLoading = false;
        mHeroKey = "";
        mAdapter.clear();
        mBinding.posterEmpty.setVisibility(View.GONE);
        requestHome();
    }

    private void focusNavAt(int position) {
        mBinding.navRecycler.setSelectedPosition(position);
        if (focusNavChild(position)) return;
        mBinding.navRecycler.post(() -> {
            if (!focusNavChild(position)) mBinding.navRecycler.requestFocus();
        });
    }

    private boolean focusNavChild(int position) {
        for (int i = 0; i < mBinding.navRecycler.getChildCount(); i++) {
            View child = mBinding.navRecycler.getChildAt(i);
            if (mBinding.navRecycler.getChildAdapterPosition(child) == position) {
                child.requestFocus();
                return true;
            }
        }
        return false;
    }

    private boolean handleNavLoop(int keyCode) {
        int count = mNavMenu.getItemCount();
        if (count <= 0) return false;
        boolean left = keyCode == KeyEvent.KEYCODE_DPAD_LEFT;
        if (getCurrentFocus() == mBinding.homeBtn) {
            focusNavAt(left ? count - 1 : 0);
            return true;
        }
        if (!focusInside(mBinding.navRecycler)) return false;
        View focus = getCurrentFocus();
        if (focus == null) return false;
        int position = mNavMenu.positionOf(focus);
        if (position < 0) return false;
        if (left) {
            if (position == 0) mBinding.homeBtn.requestFocus();
            else focusNavAt(position - 1);
        } else {
            if (position == count - 1) mBinding.homeBtn.requestFocus();
            else focusNavAt(position + 1);
        }
        return true;
    }

    /**
     * 放大的唯一依据是「焦点在不在卡片上」：焦点一旦移到分类行/菜单行，卡片立刻缩回原尺寸；
     * 焦点回到卡片行时再放大。用全局焦点回调而不是 selected 回调，因为移走焦点不会改 selected。
     */
    private void syncCardScale(View focused) {
        View card = focused;
        while (card != null && card.getParent() != mBinding.recycler) {
            ViewParent parent = card.getParent();
            card = parent instanceof View ? (View) parent : null;
        }
        for (int i = 0; i < mBinding.recycler.getChildCount(); i++) {
            View child = mBinding.recycler.getChildAt(i);
            if (child != null) {
                boolean on = child == card;
                animateCard(child, on);
                // 261124：卡片下面的长名称只在聚焦时跑马灯（TextView 的 marquee 靠 selected 驱动）
                View name = child.findViewById(R.id.name);
                if (name instanceof TextView) ((TextView) name).setSelected(on);
            }
        }
    }

    /** 首屏卡片是刚量出来的，焦点事件可能已经错过，这里补一次。 */
    private void refreshCardScale() {
        mBinding.recycler.post(() -> syncCardScale(mBinding.recycler.findFocus()));
    }

    private void animateCard(View view, boolean selected) {
        // 261124：整卡（海报 + 卡名）以卡片中心为 pivot 四面放大，卡名跟着一起变大。
        float want = selected ? CARD_SCALE : 1f;
        if (view.getScaleX() == want && view.getScaleY() == want) return;
        if (view.getWidth() > 0 && view.getHeight() > 0) {
            view.setPivotX(view.getWidth() / 2f);
            view.setPivotY(view.getHeight() / 2f);
        }
        view.animate().cancel();
        view.animate()
                .scaleX(want)
                .scaleY(want)
                .setDuration(selected ? CARD_SCALE_IN_MS : CARD_SCALE_OUT_MS)
                .start();
        // 261124：聚焦时把卡片抬 5f 的 Z，边框外会有轻微投影层次，失焦归零
        view.setTranslationZ(selected ? CARD_SCALE_Z : 0f);
    }

    /** 卡片行滚到末尾就接着拉下一页：一页 20 条，滚到底自动续，可一直往后翻。 */
    private void checkLoadMore() {
        if (mAppending || mCategoryLoading) return;
        if (TextUtils.isEmpty(mCurrentTypeId) || "home".equals(mCurrentTypeId)) return;
        if (mPageCount > 0 && mPage >= mPageCount) return;
        // 这里是 leanback 的 HorizontalGridView，LayoutManager 是它自带的 GridLayoutManager，
        // 不是 recyclerview 的 LinearLayoutManager（强转拿不到位置，之前的续拉就是卡在这），
        // 直接取焦点所在的位置判断离末尾还有几张。
        int last = mBinding.recycler.getSelectedPosition();
        if (last < 0 || last < mAdapter.size() - 4) return;
        mAppending = true;
        mPage++;
        mViewModel.categoryContent(homeKey(), mCurrentTypeId, String.valueOf(mPage), false, new HashMap<>());
    }

    private void setRecycler() {
        Style style = Style.rect();
        // 261124 实测卡图 233×349px（116.5×174.5dp），布局里写的 120×180dp 是虚值，按实测取
        float density = getResources().getDisplayMetrics().density;
        int cardWidth = Math.round(116.5f * density);
        int imageHeight = Math.round(174.5f * density);
        mAdapter = new ArrayObjectAdapter(new VodPresenter(this, style, new int[]{cardWidth, imageHeight}, true));
        mBinding.recycler.setAdapter(new ItemBridgeAdapter(mAdapter));
        mBinding.recycler.setHorizontalSpacing(ResUtil.dp2px(16));
        mBinding.recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                checkLoadMore();
            }
        });
        mBinding.getRoot().post(() -> getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((oldFocus, newFocus) -> syncCardScale(newFocus)));
        mBinding.recycler.setOnChildViewHolderSelectedListener(new OnChildViewHolderSelectedListener() {
            @Override
            public void onChildViewHolderSelected(@NonNull RecyclerView parent, @Nullable RecyclerView.ViewHolder child, int position, int subposition) {
                if (position < 0 || position >= mAdapter.size()) return;
                Object object = mAdapter.get(position);
                if (object instanceof Vod) updateHero((Vod) object);
                // 焦点走到末尾附近就续拉下一页（HorizontalGridView 的滚动监听不一定每次都回调）
                checkLoadMore();
            }
        });
        // 261124：分类行是 26dp 高的小胶囊，间距比卡片行紧
        mBinding.typeRecycler.setHorizontalSpacing(ResUtil.dp2px(12));
        mBinding.typeRecycler.setRowHeight(ResUtil.dp2px(26));
        mBinding.typeRecycler.setAdapter(mTypeAdapter = new TypeAdapter(this));
        mTypeAdapter.attach(mBinding.typeRecycler);
    }

    private void setViewModel() {
        mViewModel = new ViewModelProvider(this).get(SiteViewModel.class);
        mViewModel.getResult().observe(this, this::onResult);
        // 长按卡片弹出的换源弹窗：跨站点搜索结果 + 进度
        mViewModel.getSearch().observe(this, this::onSearchResult);
        mViewModel.getSearchProgress().observe(this, this::onSearchProgress);
    }

    private void onSearchResult(Result result) {
        if (result == null) return;
        if (sSourceVisible) sSourceResults.addAll(result.getList());
        if (mSourceDialog == null || !mSourceDialog.isShowing()) return;
        mSourceDialog.addAll(result.getList());
    }

    private void onSearchProgress(SearchProgress progress) {
        if (progress == null) return;
        if (sSourceVisible) {
            sSourceCurrent = progress.current();
            sSourceTotal = progress.total();
            sSourceFinished = progress.finished();
        }
        if (mSourceDialog == null || !mSourceDialog.isShowing()) return;
        mSourceDialog.setProgress(progress.current(), progress.total(), progress.finished());
    }

    private void loadConfig() {
        VodConfig.get().init().load(new Callback() {
            @Override
            public void success() {
                requestHome();
            }

            @Override
            public void noConfig() {
                showEmpty();
            }

            @Override
            public void error(String msg) {
                Notify.show(msg);
                showEmpty();
            }
        });
    }

    private String homeKey() {
        return VodConfig.get().getHome().getKey();
    }

    private void requestHome() {
        if (isFinishing()) return;
        mBinding.posterProgress.setVisibility(View.VISIBLE);
        mBinding.posterEmpty.setVisibility(View.GONE);
        mViewModel.homeContent();
    }

    private void onResult(Result result) {
        if (isFinishing()) return;
        List<Vod> list = result.getList();
        // 首页列表的 Vod 不带 site 对象，手动 TMDB 匹配要按「站点 key + vodId」落盘，
        // 这里统一补上来源 key（卡片角标/海报也用它回查）
        String siteKey = homeKey();
        for (Vod vod : list) if (TextUtils.isEmpty(vod.getSiteKey())) vod.setSiteKey(siteKey);
        if (mAppending) {
            mAppending = false;
            mPageCount = result.getPageCount();
            if (list.isEmpty()) {
                // 站点没有下一页了：记住这个页码，别再重复请求
                mPageCount = mPage - 1;
                return;
            }
            if (mPageCount <= 0 && list.size() < PAGE_SIZE) mPageCount = mPage;
            mAdapter.addAll(mAdapter.size(), list);
            List<Vod> appended = mTypeCache.get(mCurrentTypeId);
            if (appended != null) appended.addAll(list);
            return;
        }
        boolean fromHome = !mCategoryLoading;
        if (list.isEmpty()) {
            if (!mHomeLoaded && !result.getTypes().isEmpty()) {
                mHomeLoaded = true;
                applyTypes(result.getTypes());
                requestCategory(result.getTypes().get(0));
                return;
            }
            // 站点分类接口（豆瓣）经常直接回空，先自动补一次；仍空才认定这个分类没内容
            if (!fromHome && mCategoryRetry < 1 && mPendingClass != null && !TextUtils.isEmpty(mPendingTypeId)) {
                mCategoryRetry++;
                Class retry = mPendingClass;
                mHandler.postDelayed(() -> {
                    if (isFinishing() || !TextUtils.equals(retry.getTypeId(), mPendingTypeId)) return;
                    mCategoryLoading = true;
                    mBinding.posterProgress.setVisibility(View.VISIBLE);
                    mViewModel.categoryContent(homeKey(), retry.getTypeId(), "1", true, new HashMap<>());
                }, 400);
                return;
            }
            mBinding.posterProgress.setVisibility(View.GONE);
            mCategoryLoading = false;
            mPendingTypeId = null;
            mPendingClass = null;
            // 分类请求空返回：列表保持空态（已清），chip 高亮退回上一个真正生效的分类
            mTypeAdapter.setSelected(mCurrentTypeId);
            mBinding.posterEmpty.setVisibility(View.VISIBLE);
            return;
        }
        mHomeLoaded = true;
        mCategoryLoading = false;
        mBinding.posterProgress.setVisibility(View.GONE);
        mBinding.posterEmpty.setVisibility(View.GONE);
        mCategoryRetry = 0;
        if (fromHome) {
            mCurrentTypeId = "home";
            mPage = 1;
            mPageCount = 1;
            mHomeList.clear();
            mHomeList.addAll(list);
            mTypeCache.clear();
            if (!result.getTypes().isEmpty()) {
                mTypes.clear();
                mTypes.addAll(result.getTypes());
            }
        } else if (!TextUtils.isEmpty(mPendingTypeId)) {
            mCurrentTypeId = mPendingTypeId;
            mPage = 1;
            mPageCount = result.getPageCount();
            if (mPageCount <= 0 && list.size() < PAGE_SIZE) mPageCount = 1;
            if (mTypeCache.size() > 30) mTypeCache.clear();
            mTypeCache.put(mPendingTypeId, new ArrayList<>(list));
            mPendingClass = null;
        }
        if (mTypeAdapter.getItemCount() == 0 || (fromHome && !hasHomeChip())) applyTypes(mTypes.isEmpty() ? result.getTypes() : mTypes);
        mAdapter.clear();
        mAdapter.addAll(0, list);
        mBinding.recycler.setSelectedPosition(0);
        updateHero(list.get(0));
        refreshCardScale();
        if (getCurrentFocus() == null) mBinding.recycler.requestFocus();
    }

    private void applyTypes(List<Class> types) {
        mTypeAdapter.addAll(buildTypes(types));
        // 261124：分类行始终有一枚呈「选中」（深底+红描边），默认是第 1 枚「更新推荐」
        String selected = TextUtils.isEmpty(mCurrentTypeId) ? (mTypeAdapter.getItemCount() > 0 ? mTypeAdapter.get(0).getTypeId() : "") : mCurrentTypeId;
        mTypeAdapter.setSelected(selected);
        mBinding.typeRecycler.setVisibility(types.isEmpty() ? View.GONE : View.VISIBLE);
        mBinding.typeRecycler.setSelectedPosition(0);
    }

    /**
     * 261124 首页分类行：接口有数据时在第 1 位插入虚拟分类「更新推荐」（typeId=home），
     * 选中它就是首页原始列表（不走分类接口）。
     */
    private List<Class> buildTypes(List<Class> types) {
        List<Class> out = new ArrayList<>();
        if (!mHomeList.isEmpty()) {
            Class home = new Class();
            home.setTypeName(getString(R.string.home_recommend));
            home.setTypeId("home");
            out.add(home);
        }
        out.addAll(types);
        return out;
    }

    private boolean hasHomeChip() {
        for (int i = 0; i < mTypeAdapter.getItemCount(); i++) {
            if (mTypeAdapter.get(i).isHome()) return true;
        }
        return false;
    }

    private void requestCategory(Class item) {
        if (item == null) return;
        if (item.isHome()) {
            // 已经在看首页原列表时不再重建，避免焦点刚落到「豆瓣推荐」就闪一下
            if ("home".equals(mCurrentTypeId) && !mHomeList.isEmpty() && mAdapter.size() > 0) return;
            if (mCategoryTask != null) {
                mHandler.removeCallbacks(mCategoryTask);
                mCategoryTask = null;
            }
            mCategoryLoading = false;
            mCurrentTypeId = "home";
            mPendingTypeId = null;
            mPendingClass = null;
            mCategoryRetry = 0;
            mBinding.posterProgress.setVisibility(View.GONE);
            mBinding.posterEmpty.setVisibility(mHomeList.isEmpty() ? View.VISIBLE : View.GONE);
            mAdapter.clear();
            mAdapter.addAll(0, mHomeList);
            mBinding.recycler.setSelectedPosition(0);
            mTypeAdapter.setSelected(item.getTypeId());
            if (!mHomeList.isEmpty()) updateHero(mHomeList.get(0));
            return;
        }
        if (TextUtils.equals(item.getTypeId(), mCurrentTypeId)) return;
        // 261124 的 R0：这个分类之前成功加载过，直接拿缓存显示，别再去赌站点接口
        List<Vod> cached = mTypeCache.get(item.getTypeId());
        if (cached != null && !cached.isEmpty()) {
            if (mCategoryTask != null) {
                mHandler.removeCallbacks(mCategoryTask);
                mCategoryTask = null;
            }
            mPendingTypeId = null;
            mPendingClass = null;
            mCategoryRetry = 0;
            mCategoryLoading = false;
            mCurrentTypeId = item.getTypeId();
            mBinding.posterProgress.setVisibility(View.GONE);
            mBinding.posterEmpty.setVisibility(View.GONE);
            mAdapter.clear();
            mAdapter.addAll(0, cached);
            mBinding.recycler.setSelectedPosition(0);
            mTypeAdapter.setSelected(item.getTypeId());
            updateHero(cached.get(0));
            return;
        }
        // 只在请求真正落地后才认这个分类，避免一次请求失败后 mCurrentTypeId 先变、之后同分类被去重锁死（表现为"切不过去"）
        mPendingTypeId = item.getTypeId();
        mPendingClass = item;
        mCategoryRetry = 0;
        mTypeAdapter.setSelected(item.getTypeId());
        // 焦点划过一排 chips 会连续触发很多次，先做 180ms 去抖：只发最后停住的那个分类，
        // 否则多个并发请求返回顺序不定，晚回来的旧分类会把刚切好的列表盖掉（表现为"点了不跳转"）
        if (mCategoryTask != null) mHandler.removeCallbacks(mCategoryTask);
        Class target = item;
        mCategoryTask = () -> doRequestCategory(target);
        mHandler.postDelayed(mCategoryTask, 180);
    }

    private void doRequestCategory(Class item) {
        mCategoryTask = null;
        if (item == null || isFinishing()) return;
        if (!TextUtils.equals(item.getTypeId(), mPendingTypeId)) return;
        if (TextUtils.equals(item.getTypeId(), mCurrentTypeId)) return;
        mCategoryLoading = true;
        mBinding.posterProgress.setVisibility(View.VISIBLE);
        mBinding.posterEmpty.setVisibility(View.GONE);
        // 261124 发请求前就 C0.clear()：先清掉旧分类的卡片，别让"热门推荐"的内容挂在"热门电影"下面
        mAdapter.clear();
        mViewModel.categoryContent(homeKey(), item.getTypeId(), "1", true, new HashMap<>());
    }

    private void focusFirstPoster() {
        if (mAdapter.size() == 0) return;
        mBinding.recycler.setSelectedPosition(0);
        mBinding.recycler.requestFocus();
    }

    private boolean focusInside(View target) {
        View view = getCurrentFocus();
        while (view != null) {
            if (view == target) return true;
            ViewParent parent = view.getParent();
            view = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private boolean focusNavMenu() {
        focusNavAt(0);
        return true;
    }

    private void updateHero(Vod vod) {
        if (vod == null) return;
        mBinding.heroLogoImg.setVisibility(View.GONE);
        mBinding.heroNameText.setText(vod.getName());
        mBinding.heroNameText.setVisibility(View.VISIBLE);
        mBinding.heroMetaText.setText(buildMeta(vod, null));
        mBinding.heroMetaText.setVisibility(View.VISIBLE);
        String desc = vod.getContent();
        mBinding.heroDescText.setText(desc);
        mBinding.heroDescText.setVisibility(TextUtils.isEmpty(desc) ? View.INVISIBLE : View.VISIBLE);
        hidePosterCard();
        TmdbItem manual = mManualMatches.get(vod.getName());
        if (manual == null) manual = TmdbManualMatch.find(vod.getSiteKey(), vod.getId(), vod.getName());
        // TMDB 结果回来之前先按站点海报排一次右上小卡片：没有剧照 / TMDB 没命中时它就留在那儿，
        // 有剧照的话 applyHero 里剧照一铺上就会把它收掉（和 261124 的时序一样）。
        // 手动选过的条目先按候选竖海报排，切卡回来不会先闪一帧站点图。
        schedulePosterCard(vod, TmdbManualMatch.posterOf(manual), "");
        mHeroKey = vod.getName() + "|" + vod.getId();
        String key = mHeroKey;
        int year = parseYear(vod.getYear());
        if (manual != null) {
            mResolver.resolve(manual, vod.getName(), info -> {
                if (isFinishing() || !key.equals(mHeroKey)) return;
                applyHero(vod, info);
            });
            return;
        }
        mResolver.resolve(vod.getName(), year, info -> {
            if (isFinishing() || !key.equals(mHeroKey)) return;
            applyHero(vod, info);
        });
    }

    /** logo 高度按屏高 33% 走，和 261124 的观感一致；各设备分辨率不同也不用改 dp。 */
    private void applyHeroLogoHeight() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int height = Math.round(dm.heightPixels * 0.22f);
        // 宽度上限：261124 原件 heroLogoImg 的 maxWidth=720dp，再叠一层屏宽 45% 兜底，
        // 免得在 density 偏高的屏上 720dp 又变成半屏以上的横条。横版 logo 超宽时
        // ImageView 会按 fitStart 等比缩进去，所以观感和 261124 一致。
        int maxWidth = Math.min(ResUtil.dp2px(540), Math.round(dm.widthPixels * 0.32f));
        ViewGroup.LayoutParams params = mBinding.heroLogoImg.getLayoutParams();
        mBinding.heroLogoImg.setMaxWidth(maxWidth);
        if (params.height == height && params.width == ViewGroup.LayoutParams.WRAP_CONTENT) return;
        params.height = height;
        params.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        mBinding.heroLogoImg.setLayoutParams(params);
    }

    /** TMDB 信息到手后补齐：logo 剧名、三行简介、双评分，无横版图时右侧放竖海报。 */
    private void applyHero(Vod vod, HeroArtworkResolver.HeroInfo info) {
        if (info == null) return;
        hidePosterCard();
        if (!TextUtils.isEmpty(info.backdrop)) {
            mHeroPic = info.backdrop;
            // 先在旧背景上盖新剧照（快网下无缝）；超过 260ms 还没铺上来就丢掉旧图，
            // 换成原始 App 壁纸 + 右侧竖海报小卡片，等剧照到位再把卡片收掉
            mBinding.heroBg.loadArtwork(info.backdrop, this::hidePosterCard, () -> showPosterCard(vod, info.poster));
            schedulePosterCard(vod, info.poster, info.backdrop);
        } else {
            // 没有横版剧照：壁纸 + 右上竖海报常驻，updateHero 里排的 260ms 任务先撤掉
            mHeroPic = "";
            if (mPosterCardTask != null) {
                mHandler.removeCallbacks(mPosterCardTask);
                mPosterCardTask = null;
            }
            mBinding.heroBg.loadArtwork("");
            showPosterCard(vod, info.poster);
        }
        if (TextUtils.isEmpty(info.logo)) {
            showHeroName(vod);
        } else {
            mBinding.heroNameText.setVisibility(View.GONE);
            applyHeroLogoHeight();
            mBinding.heroLogoImg.setVisibility(View.VISIBLE);
            // logo 走 261124 的 w500 档位；这里强制按原图分辨率下载缓存。
            // 不 override 的话，Glide 会按「当时 ImageView 的测量尺寸」降采样并把这个小图记进缓存，
            // 切走再切回就命中那张小图 —— 就是"切回来变模糊"。SIZE_ORIGINAL 的缓存 key 固定，每次都是同一张高清图。
            Glide.with(this).load(info.logo).dontAnimate()
                    .override(Target.SIZE_ORIGINAL, Target.SIZE_ORIGINAL)
                    .listener(new RequestListener<Drawable>() {
                        @Override
                        public boolean onLoadFailed(@Nullable GlideException e, Object model, Target<Drawable> target, boolean isFirstResource) {
                            showHeroName(vod);
                            return false;
                        }

                        @Override
                        public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                            return false;
                        }
                    })
                    .into(mBinding.heroLogoImg);
        }
        mBinding.heroMetaText.setText(buildMeta(vod, info));
        mBinding.heroMetaText.setVisibility(View.VISIBLE);
        String desc = TextUtils.isEmpty(info.overview) ? vod.getContent() : info.overview;
        mBinding.heroDescText.setText(desc);
        mBinding.heroDescText.setVisibility(TextUtils.isEmpty(desc) ? View.INVISIBLE : View.VISIBLE);
    }

    /** 没有 TMDB logo（或 logo 加载失败）时用大号剧名文字顶上。 */
    private void showHeroName(Vod vod) {
        mBinding.heroLogoImg.setVisibility(View.GONE);
        Glide.with(this).clear(mBinding.heroLogoImg);
        mBinding.heroNameText.setText(vod.getName());
        mBinding.heroNameText.setVisibility(View.VISIBLE);
    }

    /** 剧照迟迟没铺上来时：丢掉旧背景换成原始壁纸 + 小卡片，并重新拉一次剧照等着盖回去。 */
    private void schedulePosterCard(Vod vod, String tmdbPoster, String backdrop) {
        hidePosterCard();
        mPosterCardTask = () -> {
            mPosterCardTask = null;
            mBinding.heroBg.loadArtwork("");
            showPosterCard(vod, tmdbPoster);
            if (!TextUtils.isEmpty(backdrop)) {
                mBinding.heroBg.loadArtwork(backdrop, this::hidePosterCard, () -> {
                });
            }
        };
        mHandler.postDelayed(mPosterCardTask, POSTER_CARD_DELAY);
    }

    private void hidePosterCard() {
        if (mPosterCardTask != null) {
            mHandler.removeCallbacks(mPosterCardTask);
            mPosterCardTask = null;
        }
        mBinding.posterCard.setVisibility(View.GONE);
    }

    private void showPosterCard(Vod vod, String tmdbPoster) {
        // 261124 的小卡片就是 TMDB 那张竖版海报：手动匹配换了候选 / TMDB 命中后要跟着换，
        // 只有 TMDB 还没回来（tmdbPoster 空）时才退回站点 pic
        String pic = TextUtils.isEmpty(tmdbPoster) ? vod.getPic() : tmdbPoster;
        if (TextUtils.isEmpty(pic)) {
            mBinding.posterCard.setVisibility(View.GONE);
            return;
        }
        // 尺寸与位置在代码里再钉一次：XML 里靠 gravity/margin 排布时，实测会被 measure 塌成 padding 大小
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ResUtil.dp2px(150), ResUtil.dp2px(210), Gravity.END | Gravity.TOP);
        lp.topMargin = ResUtil.dp2px(40);
        lp.rightMargin = ResUtil.dp2px(80);
        mBinding.posterCard.setLayoutParams(lp);
        mBinding.posterCard.setVisibility(View.VISIBLE);
        mBinding.posterCard.bringToFront();
        // 站点海报常带 "@Referer=...@User-Agent=..." 后缀，必须走 ImgUtil 里的 getUrl 解析，
        // 直接交给 Glide 会当成非法 URL 加载失败，卡片就只剩一层很淡的黑底
        ImgUtil.load(vod.getName(), pic, mBinding.posterCardImg, true);
    }

    /** 第一行：上映日期 · 更新集数 · 类型 · TMDB 分 · 豆瓣分（评分带图标）。 */
    private CharSequence buildMeta(Vod vod, HeroArtworkResolver.HeroInfo info) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        String year = info != null && !TextUtils.isEmpty(info.date) ? info.date.substring(0, Math.min(4, info.date.length())) : vod.getYear();
        appendPart(sb, year);
        // 261124：这一段是「更新至N集 / 全N集」（TMDB 的 number_of_episodes + status）。
        // 之前直接塞站点 remarks，才会出现「评分：7.9」这种把评分顶到第一行的写法。
        String episodes = info == null ? "" : info.episodesText;
        if (TextUtils.isEmpty(episodes)) episodes = episodesFromRemarks(vod.getRemarks());
        appendPart(sb, episodes);
        String type = vod.getTypeName();
        if (TextUtils.isEmpty(type) && info != null) type = info.genre;
        appendPart(sb, type);
        if (info != null && info.vote > 0) appendScore(sb, R.drawable.ic_tmdb_logo, info.vote);
        if (info != null && info.douban > 0) appendScore(sb, R.drawable.ic_douban_dou, info.douban);
        return sb;
    }

    /** TMDB 没给集数时，退站点备注里真正的集数（含「集/期/季/全/完结」才用，别把「评分：7.9」「HD」捎上）。 */
    private String episodesFromRemarks(String remarks) {
        if (TextUtils.isEmpty(remarks)) return "";
        String value = remarks.trim();
        if (value.contains("集") || value.contains("期") || value.contains("季") || value.contains("全") || value.contains("完结")) return value;
        return "";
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

    private int parseYear(String value) {
        if (TextUtils.isEmpty(value)) return 0;
        try {
            return Integer.parseInt(value.trim().substring(0, 4));
        } catch (Throwable e) {
            return 0;
        }
    }

    private void showEmpty() {
        mAdapter.clear();
        mBinding.posterProgress.setVisibility(View.GONE);
        mBinding.posterEmpty.setVisibility(View.VISIBLE);
    }

    @Override
    public void onItemClick(Vod item) {
        if (item == null || item.isAction()) return;
        // 261124 的首页卡片点击（j(Vod)）：folder 是「二级分类入口」，必须当分类列表打开，
        // 之前一律当视频跳，遇到 folder 卡片就会卡住/没反应——这就是"热门推荐里点热门电影不跳"的来源
        String key = TextUtils.isEmpty(item.getSiteKey()) ? homeKey() : item.getSiteKey();
        if (item.isFolder()) {
            VodActivity.start(this, key, Result.folder(item));
            return;
        }
        // 站点 key 与 id 照 261124 取（当前首页站点 + vod.id），备注一并带过去给详情页顶部
        String id = TextUtils.isEmpty(item.getId()) ? item.getName() : item.getId();
        DetailActivity.start(this, key, id, item.getName(), item.getPic(), item.getRemarks());
    }

    @Override
    public boolean onLongClick(Vod item) {
        if (item == null || item.isAction()) return false;
        openSourceSearch(item);
        return true;
    }

    /**
     * 5569：长按首页卡片弹出「换源」弹窗，跨站点搜同名资源；弹窗里选中结果直接进详情，
     * 返回后弹窗仍在、焦点留在刚才那张卡上（弹窗自己不 dismiss）。
     */
    private void openSourceSearch(Vod item) {
        if (isFinishing()) return;
        String keyword = item.getName();
        List<Site> sites = new ArrayList<>();
        for (Site site : VodConfig.get().getSites()) if (site.isSearchable()) sites.add(site);
        if (mSourceDialog != null) mSourceDialog.dismiss();
        // 重新开一次搜索：把上次的快照清掉
        sSourceVisible = true;
        sSourceKeyword = keyword;
        sSourceResults.clear();
        sSourceCurrent = 0;
        sSourceTotal = 0;
        sSourceFinished = false;
        sSourceSelected = 0;
        sSourceFilter = "";
        mSourceDialog = SourceSearchDialog.create(this).keyword(keyword).sites(sites).filter(sSourceFilter)
                .listener(sourceListener()).onBack(() -> sSourceVisible = false).onDismiss(() -> sSourceVisible = false);
        mSourceDialog.show();
        if (sites.isEmpty()) return;
        mViewModel.searchContent(sites, keyword, true);
    }

    private void openSourceDetail(Vod item) {
        if (item == null || isFinishing()) return;
        // 记住焦点停在哪张，先把弹窗收起（MuMu 会重建首页，留着也看不到），回来时按快照原样还回去
        if (mSourceDialog != null) {
            sSourceSelected = mSourceDialog.selected();
            sSourceFilter = mSourceDialog.filter();
            mSourceDialog.dismiss();
        }
        // 结果是其它站点的条目，key/id 取它自己的，别用当前首页站点
        String key = TextUtils.isEmpty(item.getSiteKey()) ? homeKey() : item.getSiteKey();
        String id = TextUtils.isEmpty(item.getId()) ? item.getName() : item.getId();
        DetailActivity.start(this, key, id, item.getName(), item.getPic(), item.getRemarks());
    }

    @Override
    public void onItemClick(Class item) {
        requestCategory(item);
        mBinding.posterEmpty.setVisibility(View.GONE);
    }

    @Override
    public void onLongPress(Class item) {
    }

    @Override
    public void onRefresh(Class item) {
        requestHome();
    }

    @Override
    protected void onBackInvoked() {
        if (mQuickHistory) {
            exitQuickHistory();
            return;
        }
        if (mHistoryFragment != null && mHistoryFragment.isDeleteMode()) {
            mHistoryFragment.cancelDelete();
            return;
        }
        moveTaskToBack(true);
    }

    /**
     * 261124 dispatchKeyEvent 的 DOWN 分支：卡片行有焦点时按方向下键，弹出 TMDB 手动匹配弹窗，
     * 选中候选后就用它重取 hero（剧照 / logo / 简介 / 评分），并记住这条剧名的选择。
     */
    private boolean openTmdbMatch() {
        int position = mBinding.recycler.getSelectedPosition();
        if (position < 0 || position >= mAdapter.size()) return false;
        Object object = mAdapter.get(position);
        if (!(object instanceof Vod)) return false;
        Vod vod = (Vod) object;
        if (vod.isFolder() || vod.isAction()) return false;
        TmdbMatchDialog.create().vod(vod).listener((v, tmdb, season) -> {
            if (v == null || tmdb == null) return;
            mManualMatches.put(v.getName(), tmdb);
            // 手动选择必须落盘（261124 同款）：否则切走再切回来、或重进页面，
            // hero 又会按剧名自动匹配回原来那一条
            TmdbManualMatch.remember(v.getSiteKey(), v.getId(), v.getName(), tmdb);
            // 261124：选了别的候选，首页这张小卡片的竖海报也要跟着换成 TMDB 那张，并亮 TMDB 角标
            v.setTmdbMatched(true);
            String cardPoster = TmdbImageSelector.posterTier(tmdb.getPosterUrl());
            if (!TextUtils.isEmpty(cardPoster)) v.setPic(cardPoster);
            // 小卡片正显示时立即换成这张候选海报，跟大海报一起换（261124 同款：竖海报恒等于当前 TMDB 候选）
            if (!TextUtils.isEmpty(cardPoster) && mBinding.posterCard.getVisibility() == View.VISIBLE) showPosterCard(v, cardPoster);
            int cardIndex = mAdapter.indexOf(v);
            if (cardIndex >= 0) mAdapter.notifyItemRangeChanged(cardIndex, 1);
            mHeroKey = v.getName() + "|" + v.getId();
            String key = mHeroKey;
            // 点中候选后立刻把这张卡自带的横版剧照铺上，detail（logo/简介/评分）回来再整体刷新，
            // 否则等接口那几百毫秒里 hero 只有旧图、看起来像"闪了一下"
            String quick = TmdbImageSelector.tierUrl(tmdb.getBackdropUrl(), "w1920");
            if (!TextUtils.isEmpty(quick)) mBinding.heroBg.loadArtwork(quick, this::hidePosterCard, null);
            mResolver.resolve(tmdb, v.getName(), info -> {
                if (isFinishing() || !key.equals(mHeroKey)) return;
                applyHero(v, info);
            });
        }).show(this);
        return true;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int keyCode = event.getKeyCode();
            if (keyCode == KeyEvent.KEYCODE_MENU) {
                SettingActivity.start(this);
                return true;
            }
            if (mQuickHistory) {
                if (handleQuickHistoryKey(keyCode, event)) return true;
            } else {
                // 小房子聚焦态再按上键：立刻切到快速历史（261124 的 quick history）
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP && getCurrentFocus() == mBinding.homeBtn) {
                    enterQuickHistory();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && focusInside(mBinding.recycler) && openTmdbMatch()) return true;
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP && !focusInside(mBinding.navRecycler) && !focusInside(mBinding.homeBtn)) {
                    boolean hasChips = mBinding.typeRecycler.getVisibility() == View.VISIBLE;
                    // 261124：从分类行上移优先落到左侧小房子，而不是第一个菜单项
                    if (!hasChips || focusInside(mBinding.typeRecycler)) {
                        if (mBinding.homeBtn.requestFocus()) return true;
                    }
                }
                if ((keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) && handleNavLoop(keyCode)) return true;
            }
        }
        boolean handled = super.dispatchKeyEvent(event);
        // 按键驱动焦点变化后校正卡片大小：焦点在卡片上才放大，移到分类/菜单/小房子立刻缩回
        if (event.getAction() == KeyEvent.ACTION_UP && !mQuickHistory) mBinding.recycler.post(() -> syncCardScale(getCurrentFocus()));
        return handled;
    }
}













