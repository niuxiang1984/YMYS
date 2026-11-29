package com.fongmi.android.tv.ui.activity;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.ViewParent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.OnChildViewHolderSelectedListener;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Class;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Style;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.ActivityHomeV2Binding;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.impl.SiteListener;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.ui.adapter.NavMenuAdapter;
import com.fongmi.android.tv.ui.adapter.TypeAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.dialog.SiteDialog;
import com.fongmi.android.tv.ui.presenter.VodPresenter;
import com.fongmi.android.tv.utils.HeroArtworkResolver;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * 261124 形态的首页 V2：全屏 hero 剧照 + 底部 hero 信息 + 分类 chips + 单行 215dp 海报。
 *
 * <p>数据仍走聚合站点的 homeContent（与旧首页同源），hero 底图按当前焦点剧集额外拉一次 TMDB
 * images（<a href="HeroArtworkResolver">HeroArtworkResolver</a>，横版优先）。
 */
public class HomeV2Activity extends BaseActivity implements VodPresenter.OnClickListener, TypeAdapter.OnClickListener, NavMenuAdapter.OnClickListener, SiteListener {

    private ActivityHomeV2Binding mBinding;
    private SiteViewModel mViewModel;
    private ArrayObjectAdapter mAdapter;
    private TypeAdapter mTypeAdapter;
    private NavMenuAdapter mNavMenu;
    private final HeroArtworkResolver mResolver = new HeroArtworkResolver();
    private String mHeroKey = "";
    private boolean mHomeLoaded;
    private boolean mCategoryLoading;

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
    }

    private void setNavMenu() {
        mBinding.navRecycler.setAdapter(mNavMenu = new NavMenuAdapter(this));
        List<NavMenuAdapter.NavItem> items = new ArrayList<>();
        items.add(new NavMenuAdapter.NavItem(getString(R.string.home_vod), R.string.home_vod));
        items.add(new NavMenuAdapter.NavItem(getString(R.string.home_search), R.string.home_search));
        items.add(new NavMenuAdapter.NavItem(getString(R.string.home_keep), R.string.home_keep));
        items.add(new NavMenuAdapter.NavItem(getString(R.string.home_history_button), R.string.home_history_button));
        if (LiveConfig.hasUrl()) items.add(new NavMenuAdapter.NavItem(getString(R.string.home_live), R.string.home_live));
        items.add(new NavMenuAdapter.NavItem(getString(R.string.home_setting), R.string.home_setting));
        items.add(new NavMenuAdapter.NavItem(getString(R.string.home_site), NavMenuAdapter.ACTION_SITE));
        mNavMenu.addAll(items);
    }

    @Override
    public void onNavClick(NavMenuAdapter.NavItem item) {
        int action = item.getAction();
        if (action == NavMenuAdapter.ACTION_SITE) SiteDialog.create().show(this);
        else if (action == R.string.home_vod) focusFirstPoster();
        else if (action == R.string.home_search) SearchActivity.start(this);
        else if (action == R.string.home_keep) KeepActivity.start(this);
        else if (action == R.string.home_history_button) HistoryActivity.start(this);
        else if (action == R.string.home_live) LiveActivity.start(this);
        else if (action == R.string.home_setting) SettingActivity.start(this);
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
        mBinding.homeBtn.setOnClickListener(v -> focusFirstPoster());
    }

    private void setRecycler() {
        Style style = Style.rect();
        int cardHeight = ResUtil.dp2px(215);
        int cardWidth = (int) (cardHeight * style.getRatio());
        mAdapter = new ArrayObjectAdapter(new VodPresenter(this, style, new int[]{cardWidth, cardHeight}));
        mBinding.recycler.setAdapter(new ItemBridgeAdapter(mAdapter));
        mBinding.recycler.setHorizontalSpacing(ResUtil.dp2px(16));
        mBinding.recycler.setOnChildViewHolderSelectedListener(new OnChildViewHolderSelectedListener() {
            @Override
            public void onChildViewHolderSelected(@NonNull RecyclerView parent, @Nullable RecyclerView.ViewHolder child, int position, int subposition) {
                if (position < 0 || position >= mAdapter.size()) return;
                Object object = mAdapter.get(position);
                if (object instanceof Vod) updateHero((Vod) object);
            }
        });
        mBinding.typeRecycler.setHorizontalSpacing(ResUtil.dp2px(16));
        mBinding.typeRecycler.setRowHeight(ResUtil.dp2px(40));
        mBinding.typeRecycler.setAdapter(mTypeAdapter = new TypeAdapter(this));
    }

    private void setViewModel() {
        mViewModel = new ViewModelProvider(this).get(SiteViewModel.class);
        mViewModel.getResult().observe(this, this::onResult);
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
        if (list.isEmpty()) {
            if (!mHomeLoaded && !result.getTypes().isEmpty()) {
                mHomeLoaded = true;
                applyTypes(result.getTypes());
                requestCategory(result.getTypes().get(0));
                return;
            }
            mBinding.posterProgress.setVisibility(View.GONE);
            if (!mCategoryLoading) mBinding.posterEmpty.setVisibility(View.VISIBLE);
            return;
        }
        mHomeLoaded = true;
        mCategoryLoading = false;
        mBinding.posterProgress.setVisibility(View.GONE);
        mBinding.posterEmpty.setVisibility(View.GONE);
        if (mTypeAdapter.getItemCount() == 0 && !result.getTypes().isEmpty()) applyTypes(result.getTypes());
        mAdapter.clear();
        mAdapter.addAll(0, list);
        mBinding.recycler.setSelectedPosition(0);
        updateHero(list.get(0));
        if (getCurrentFocus() == null) mBinding.recycler.requestFocus();
    }

    private void applyTypes(List<Class> types) {
        mTypeAdapter.addAll(types);
        mBinding.typeRecycler.setVisibility(types.isEmpty() ? View.GONE : View.VISIBLE);
        mBinding.typeRecycler.setSelectedPosition(0);
    }

    private void requestCategory(Class item) {
        if (item == null) return;
        mCategoryLoading = true;
        mBinding.posterProgress.setVisibility(View.VISIBLE);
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
        mBinding.navRecycler.setSelectedPosition(0);
        boolean focused = mBinding.navRecycler.requestFocus();
        if (focused) return true;
        View child = mBinding.navRecycler.getChildAt(0);
        if (child != null && child.requestFocus()) return true;
        mBinding.navRecycler.post(() -> {
            mBinding.navRecycler.setSelectedPosition(0);
            View c = mBinding.navRecycler.getChildAt(0);
            if (c != null) c.requestFocus();
            else mBinding.navRecycler.requestFocus();
        });
        return true;
    }

    private void updateHero(Vod vod) {
        if (vod == null) return;
        mBinding.heroNameText.setText(vod.getName());
        mBinding.heroNameText.setVisibility(View.VISIBLE);
        String meta = vod.getRemarks();
        mBinding.heroMetaText.setText(meta);
        mBinding.heroMetaText.setVisibility(TextUtils.isEmpty(meta) ? View.INVISIBLE : View.VISIBLE);
        String desc = vod.getContent();
        mBinding.heroDescText.setText(desc);
        mBinding.heroDescText.setVisibility(TextUtils.isEmpty(desc) ? View.INVISIBLE : View.VISIBLE);
        mHeroKey = vod.getName() + "|" + vod.getId();
        String key = mHeroKey;
        mResolver.resolve(vod.getName(), url -> {
            if (isFinishing() || !key.equals(mHeroKey)) return;
            if (TextUtils.isEmpty(url)) return;
            mBinding.heroBg.loadArtwork(url);
        });
    }

    private void showEmpty() {
        mAdapter.clear();
        mBinding.posterProgress.setVisibility(View.GONE);
        mBinding.posterEmpty.setVisibility(View.VISIBLE);
    }

    @Override
    public void onItemClick(Vod item) {
        if (item == null || item.isAction()) return;
        VideoActivity.start(this, homeKey(), item.getId(), item.getName(), item.getPic());
    }

    @Override
    public boolean onLongClick(Vod item) {
        if (item == null || item.isAction()) return false;
        CollectActivity.start(this, item.getName());
        return true;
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
        moveTaskToBack(true);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int keyCode = event.getKeyCode();
            if (keyCode == KeyEvent.KEYCODE_MENU) {
                SettingActivity.start(this);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP && !focusInside(mBinding.navRecycler)) {
                boolean hasChips = mBinding.typeRecycler.getVisibility() == View.VISIBLE;
                if (!hasChips || focusInside(mBinding.typeRecycler)) {
                    boolean focused = focusNavMenu();
                    android.util.Log.d("HomeV2", "UP->nav chips=" + hasChips + " ok=" + focused + " cur=" + getCurrentFocus());
                    if (focused) return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }
}
