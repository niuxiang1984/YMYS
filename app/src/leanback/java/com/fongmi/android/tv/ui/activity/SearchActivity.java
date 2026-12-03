package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.bean.Word;
import com.fongmi.android.tv.databinding.ActivitySearchBinding;
import com.fongmi.android.tv.databinding.AdapterSearchSiteBinding;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.model.SearchProgress;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.setting.SiteGroupOrderStore;
import com.fongmi.android.tv.setting.SiteHealthStore;
import com.fongmi.android.tv.ui.adapter.HotWordAdapter;
import com.fongmi.android.tv.ui.adapter.RecordAdapter;
import com.fongmi.android.tv.ui.adapter.SearchAdapter;
import com.fongmi.android.tv.ui.adapter.WordAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.custom.CustomKeyboard;
import com.fongmi.android.tv.ui.custom.CustomTextListener;
import com.fongmi.android.tv.ui.custom.CustomWallView;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.fongmi.android.tv.ui.dialog.SiteDialog;
import com.fongmi.android.tv.utils.FileUtil;
import com.fongmi.android.tv.utils.KeyUtil;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.SearchSuggest;
import com.fongmi.android.tv.utils.Util;
import com.fongmi.android.tv.utils.ZhuToPin;
import com.github.catvod.net.OkHttp;
import com.google.android.flexbox.FlexDirection;
import com.google.android.flexbox.FlexboxLayoutManager;
import com.google.common.net.HttpHeaders;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import okhttp3.Call;
import okhttp3.Response;

public class SearchActivity extends BaseActivity implements WordAdapter.OnClickListener, RecordAdapter.OnClickListener, CustomKeyboard.Callback {

    private static final int HOT_LIMIT = 20;

    private ActivitySearchBinding mBinding;
    private RecordAdapter mRecordAdapter;
    private WordAdapter mWordAdapter;
    private HotWordAdapter mHotTvAdapter;
    private HotWordAdapter mHotMovieAdapter;
    private HotWordAdapter mHotVarietyAdapter;
    private List<Word.Data> mIqiyiWords = new ArrayList<>();
    private List<Word.Data> mTencentWords = new ArrayList<>();
    private String mScopeGroup = "";
    private boolean mCurrentSite;
    private int mSuggestSeq;

    // 结果内嵌区（261124 resultSection）
    private SiteViewModel mViewModel;
    private SearchAdapter mResultAdapter;
    private ChipAdapter mChipAdapter;
    private final List<Vod> mAllVods = new ArrayList<>();
    private final List<Chip> mChips = new ArrayList<>();
    private final Map<String, Integer> mSiteCounts = new LinkedHashMap<>();
    private final Map<String, List<Vod>> mSiteVods = new LinkedHashMap<>();
    private String mChipKey = "all";
    private String mConfirmedKey;
    private boolean mResultShown;
    private boolean mResultDone;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, SearchActivity.class));
    }

    /** 带上进搜索前那一屏的大海报，搜索页拿它当模糊背景（261124 行为）。 */
    public static void startWithWall(Activity activity, String wallPic) {
        Intent intent = new Intent(activity, SearchActivity.class);
        intent.putExtra("wallPic", wallPic);
        activity.startActivity(intent);
    }

    public static void start(Activity activity, String keyword) {
        start(activity, keyword, null);
    }

    public static void start(Activity activity, String keyword, String siteKey) {
        start(activity, keyword, siteKey, null, null);
    }

    public static void start(Activity activity, String keyword, String siteKey, String pic, String wallPic) {
        Intent intent = new Intent(activity, SearchActivity.class);
        intent.putExtra("keyword", keyword);
        intent.putExtra("siteKey", siteKey);
        intent.putExtra("pic", pic);
        intent.putExtra("wallPic", wallPic);
        activity.startActivity(intent);
    }

    public static void directFromHistory(Activity activity, History history) {
        directFromHistory(activity, history, history.getVodName(), VodConfig.getCid());
    }

    public static void directFromHistory(Activity activity, History history, String keyword) {
        directFromHistory(activity, history, keyword, VodConfig.getCid());
    }

    public static void directFromHistory(Activity activity, History history, String keyword, int targetCid) {
        CollectActivity.startFromHistory(activity, history, keyword, targetCid);
    }

    public static void direct(Activity activity, String keyword) {
        direct(activity, keyword, null, null, null);
    }

    public static void direct(Activity activity, String keyword, String siteKey, String pic, String wallPic) {
        CollectActivity.start(activity, keyword, siteKey, null, pic, wallPic);
    }

    private String getKeyword() {
        String keyword = getIntent().getStringExtra("keyword");
        return keyword != null ? keyword : "";
    }

    private String getSiteKey() {
        String siteKey = getIntent().getStringExtra("siteKey");
        return siteKey != null ? siteKey : "";
    }

    private Site getHome() {
        return VodConfig.get().getHome();
    }

    private String getPic() {
        return getIntent().getStringExtra("pic");
    }

    private String getWallPic() {
        return getIntent().getStringExtra("wallPic");
    }

    private boolean empty() {
        return mBinding.keyword.getText().toString().trim().isEmpty();
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivitySearchBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mCurrentSite = !TextUtils.isEmpty(getSiteKey());
        CustomKeyboard.init(this, mBinding);
        // 搜索框不许闪：关掉光标（光标闪烁同样算「闪」），配合 CustomSearchView 里已删掉的呼吸动效
        mBinding.keyword.setCursorVisible(false);
        setRecyclerView();
        setResultView();
        checkKeyword();
        loadBlurWall();
        onSearch();
    }

    @Override
    protected void initEvent() {
        mBinding.keyword.setOnEditorActionListener((textView, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) onSearch();
            return true;
        });
        mBinding.keyword.addTextChangedListener(new CustomTextListener() {
            @Override
            public void afterTextChanged(Editable s) {
                getWord(s.toString());
            }
        });
        mBinding.mic.setOnClickListener(v -> onSearch());
    }

    private void setRecyclerView() {
        setWordRecycler(mBinding.wordRecycler, mWordAdapter = new WordAdapter(this));
        setHotRecycler(mBinding.hotTvRecycler, mHotTvAdapter = new HotWordAdapter(this));
        setHotRecycler(mBinding.hotMovieRecycler, mHotMovieAdapter = new HotWordAdapter(this));
        setHotRecycler(mBinding.hotVarietyRecycler, mHotVarietyAdapter = new HotWordAdapter(this));
        mBinding.recordRecycler.setHasFixedSize(false);
        mBinding.recordRecycler.setLayoutManager(new FlexboxLayoutManager(this, FlexDirection.ROW));
        mBinding.recordRecycler.setAdapter(mRecordAdapter = new RecordAdapter(this));
        // 行高 38dp（胶囊 26dp + 上下各 6dp 外边距，与 261124 的 item margin 6dip 一致）：历史三行、建议两行
        mBinding.recordRecycler.setMaxHeight(ResUtil.dp2px(38 * 3));
        mBinding.wordRecycler.setMaxHeight(ResUtil.dp2px(38 * 2));
    }



    private void setWordRecycler(RecyclerView recyclerView, WordAdapter adapter) {
        recyclerView.setItemAnimator(null);
        recyclerView.setHasFixedSize(false);
        recyclerView.setLayoutManager(new FlexboxLayoutManager(this, FlexDirection.ROW));
        recyclerView.setAdapter(adapter);
    }

    private void setHotRecycler(RecyclerView recyclerView, HotWordAdapter adapter) {
        recyclerView.setItemAnimator(null);
        recyclerView.setHasFixedSize(false);
        recyclerView.setLayoutManager(new FlexboxLayoutManager(this, FlexDirection.ROW));
        recyclerView.setAdapter(adapter);
    }

    private void checkKeyword() {
        setKeyword(getKeyword());
        getWord(getKeyword());
    }

    private void setKeyword(String text) {
        mBinding.keyword.setText(text);
        mBinding.keyword.setSelection(text.length());
    }

    private void getWord(String text) {
        if (text.isEmpty()) getHot();
        else getSuggest(text);
    }

    private List<Word.Data> capWords(List<Word.Data> items) {
        if (items == null || items.size() <= 12) return items;
        return new ArrayList<>(items.subList(0, 12));
    }

    private void getHot() {
        mSuggestSeq++;
        showHot(true);
        // 261124 只有一个「热搜」词区：360kan cat=1（综合热榜），不再分电视/电影/综艺三组
        mWordAdapter.setItems(capWords(hotItems(Setting.getHotTv())));
        OkHttp.newCall(rankUrl(1), Map.of(HttpHeaders.REFERER, "https://www.360kan.com/rank/general")).enqueue(getHotCallback());
    }

    private Callback getHotCallback() {
        return new Callback() {
            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                String result = response.body().string();
                if (TextUtils.isEmpty(result)) return;
                App.post(() -> {
                    if (empty()) return;
                    Setting.putHotTv(result);
                    mWordAdapter.setItems(capWords(hotItems(result)));
                });
            }
        };
    }

    private void getSuggest(String text) {
        showHot(false);
        mBinding.word.setText(R.string.search_suggest);
        int seq = ++mSuggestSeq;
        mIqiyiWords = new ArrayList<>();
        mTencentWords = new ArrayList<>();
        String keyword = ZhuToPin.get(text);
        OkHttp.newCall(SearchSuggest.iqiyiUrl(keyword)).enqueue(getSuggestCallback(seq, false));
        OkHttp.newCall(SearchSuggest.tencentUrl(keyword)).enqueue(getSuggestCallback(seq, true));
    }

    private String rankUrl(int cat) {
        return "https://api.web.360kan.com/v1/rank?cat=" + cat;
    }

    private void showHot(boolean show) {
        mBinding.word.setText(show ? R.string.search_hot : R.string.search_suggest);
        mBinding.word.setVisibility(View.VISIBLE);
        mBinding.wordRecycler.setVisibility(View.VISIBLE);
        // 261124 没有分组榜单，占位视图恒隐藏
        mBinding.hotGroup.setVisibility(View.GONE);
    }

    private List<Word.Data> hotItems(String result) {
        List<Word.Data> data = Word.objectFrom(result).getData();
        return new ArrayList<>(data.subList(0, Math.min(data.size(), HOT_LIMIT)));
    }

    private Callback getHotCallback(HotWordAdapter adapter, HotSaver saver) {
        return new Callback() {
            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                String result = response.body().string();
                if (TextUtils.isEmpty(result)) return;
                App.post(() -> setHotAdapter(adapter, saver, result));
            }
        };
    }

    private void setHotAdapter(HotWordAdapter adapter, HotSaver saver, String result) {
        if (!empty()) return;
        saver.save(result);
        adapter.setItems(hotItems(result));
    }

    private Callback getSuggestCallback(int seq, boolean tencent) {
        return new Callback() {
            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                String result = response.body().string();
                if (TextUtils.isEmpty(result)) return;
                App.post(() -> setSuggestAdapter(seq, result, tencent));
            }
        };
    }

    private void setSuggestAdapter(int seq, String result, boolean tencent) {
        if (seq != mSuggestSeq || empty()) return;
        if (tencent) mTencentWords = SearchSuggest.parseTencent(result);
        else mIqiyiWords = SearchSuggest.parseIqiyi(result);
        mWordAdapter.setItems(capWords(SearchSuggest.merge(mIqiyiWords, mTencentWords)));
    }

    @Override
    public void onItemClick(String text) {
        setKeyword(text);
        onSearch();
    }

    @Override
    public void onDataChanged(int size) {
        mBinding.recordLayout.setVisibility(size == 0 ? View.GONE : View.VISIBLE);
        if (size == 0) focusFirstWord();
    }

    @Override
    public void onSearch() {
        if (empty()) return;
        String keyword = mBinding.keyword.getText().toString().trim();
        App.post(() -> mRecordAdapter.add(keyword), 250);
        Util.hideKeyboard(mBinding.keyword);
        showResult(keyword);
    }

    private void setResultView() {
        mResultAdapter = new SearchAdapter(new SearchAdapter.OnClickListener() {
            @Override
            public void onItemClick(Vod item) {
                openVod(item);
            }

            @Override
            public boolean onItemKey(int position, int keyCode, KeyEvent event) {
                return false;
            }
        }, Math.round(116.5f * getResources().getDisplayMetrics().density), Math.round(174.5f * getResources().getDisplayMetrics().density), false);
        mBinding.resultRecycler.setItemAnimator(null);
        mBinding.resultRecycler.setLayoutManager(new LinearLayoutManager(this, RecyclerView.HORIZONTAL, false));
        mBinding.resultRecycler.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(@NonNull android.graphics.Rect outRect, @NonNull View view, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
                // 261124：卡与卡之间 16dp，首张不吃左边距；不依赖条目数，避免增量插入时首张的右偏移还是“只有一条”的旧值
                outRect.left = parent.getChildAdapterPosition(view) <= 0 ? 0 : ResUtil.dp2px(16);
                outRect.right = 0;
                outRect.top = 0;
                outRect.bottom = 0;
            }
        });
        mBinding.resultRecycler.setAdapter(mResultAdapter);
        mChipAdapter = new ChipAdapter();
        mBinding.siteRecycler.setItemAnimator(null);
        mBinding.siteRecycler.setLayoutManager(new LinearLayoutManager(this, RecyclerView.HORIZONTAL, false));
        mBinding.siteRecycler.setAdapter(mChipAdapter);
        mViewModel = new ViewModelProvider(this).get(SiteViewModel.class).init();
        mViewModel.getSearch().observe(this, this::onSiteResult);
        mViewModel.getSearchProgress().observe(this, this::onSearchProgress);
    }

    private void showResult(String keyword) {
        mChipKey = "all";
        mConfirmedKey = null;
        mResultShown = true;
        mResultDone = false;
        mAllVods.clear();
        mChips.clear();
        mSiteCounts.clear();
        mSiteVods.clear();
        mResultAdapter.clear();
        mChips.add(new Chip("all", getString(R.string.search_all_sites)));
        mChipAdapter.notifyDataSetChanged();
        mBinding.resultSection.setVisibility(View.VISIBLE);
        mBinding.resultEmpty.setVisibility(View.GONE);
        mBinding.resultProgress.setVisibility(View.VISIBLE);
        mBinding.resultProgress.setText(R.string.search_loading_tips);
        mViewModel.searchContent(getSearchSites(), keyword, false);
        // 261124：点搜索后红胶囊直接落在「全部」上
        mBinding.siteRecycler.post(this::focusFirstChip);
    }

    /**
     * 261124 搜索页背景：把进入搜索前那一屏的大海报（首页 hero 剧照）压暗模糊当底；
     * 没有 hero 图（比如从别处直接进搜索）才退回当前壁纸。
     */
    private void loadBlurWall() {
        String pic = getWallPic();
        if (!TextUtils.isEmpty(pic)) {
            Glide.with(this).asBitmap().load(pic).override(360, 203).centerCrop().into(new CustomTarget<Bitmap>() {
                @Override
                public void onResourceReady(@NonNull Bitmap resource, Transition<? super Bitmap> transition) {
                    applyBlur(resource, 4);
                }

                @Override
                public void onLoadCleared(@Nullable Drawable placeholder) {
                }

                @Override
                public void onLoadFailed(@Nullable Drawable errorDrawable) {
                    applyBlur(decodeWall(), 6);
                }
            });
            return;
        }
        applyBlur(decodeWall(), 6);
    }

    private void applyBlur(Bitmap src, int divisor) {
        if (src == null || isFinishing()) return;
        try {
            int width = Math.max(1, src.getWidth() / divisor);
            int height = Math.max(1, src.getHeight() / divisor);
            Bitmap small = Bitmap.createScaledBitmap(src, width, height, true);
            Bitmap blur = boxBlur(small, 3);
            if (small != src) small.recycle();
            mBinding.wallBlur.setImageBitmap(blur);
            mBinding.wallBlur.setVisibility(View.VISIBLE);
            mBinding.wallMask.setVisibility(View.VISIBLE);
        } catch (Throwable ignored) {
        }
    }

    private Bitmap decodeWall() {
        try {
            int wall = Setting.getWall();
            if (Setting.getWallType() == 0 && wall > 0) {
                int res = CustomWallView.getBuiltInRes(wall);
                if (res != 0) return BitmapFactory.decodeResource(getResources(), res);
            }
            File file = FileUtil.getWallCache();
            if (file.exists()) return BitmapFactory.decodeFile(file.getAbsolutePath());
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Bitmap boxBlur(Bitmap in, int radius) {
        int width = in.getWidth();
        int height = in.getHeight();
        int[] pixels = new int[width * height];
        int[] temp = new int[width * height];
        in.getPixels(pixels, 0, width, 0, 0, width, height);
        for (int pass = 0; pass < 3; pass++) {
            blurLine(pixels, temp, width, height, radius, true);
            blurLine(temp, pixels, width, height, radius, false);
        }
        Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        out.setPixels(pixels, 0, width, 0, 0, width, height);
        return out;
    }

    private static void blurLine(int[] src, int[] dst, int width, int height, int radius, boolean horizontal) {
        int length = horizontal ? width : height;
        int lines = horizontal ? height : width;
        int count = radius * 2 + 1;
        for (int line = 0; line < lines; line++) {
            int r = 0, g = 0, b = 0;
            for (int i = -radius; i <= radius; i++) {
                int c = src[index(line, clamp(i, length), width, horizontal)];
                r += (c >> 16) & 0xFF;
                g += (c >> 8) & 0xFF;
                b += c & 0xFF;
            }
            for (int i = 0; i < length; i++) {
                dst[index(line, i, width, horizontal)] = 0xFF000000 | ((r / count) << 16) | ((g / count) << 8) | (b / count);
                int add = src[index(line, clamp(i + radius + 1, length), width, horizontal)];
                int sub = src[index(line, clamp(i - radius, length), width, horizontal)];
                r += ((add >> 16) & 0xFF) - ((sub >> 16) & 0xFF);
                g += ((add >> 8) & 0xFF) - ((sub >> 8) & 0xFF);
                b += (add & 0xFF) - (sub & 0xFF);
            }
        }
    }

    private static int index(int line, int pos, int width, boolean horizontal) {
        return horizontal ? line * width + pos : pos * width + line;
    }

    private static int clamp(int value, int length) {
        return value < 0 ? 0 : Math.min(value, length - 1);
    }

    private void collapseResult() {
        if (mViewModel != null) mViewModel.stopSearch();
        mResultShown = false;
        mResultDone = false;
        mBinding.resultSection.setVisibility(View.GONE);
        mBinding.keyword.requestFocus();
        mBinding.keyword.setSelection(mBinding.keyword.length());
    }

    private List<Site> getSearchSites() {
        String siteKey = getSearchSiteKey();
        List<Site> sites = new ArrayList<>();
        for (Site site : VodConfig.get().getSites()) {
            if (!site.isSearchable()) continue;
            if (!siteKey.isEmpty() && !site.getKey().equals(siteKey)) continue;
            if (!mScopeGroup.isEmpty() && !site.inGroup(mScopeGroup)) continue;
            sites.add(site);
        }
        if (Setting.getSearchResultSort() != 1) SiteHealthStore.sortSites(sites);
        return sites;
    }

    private void onSiteResult(Result result) {
        if (result == null || !mResultShown) return;
        Vod vod = result.getVod();
        List<Vod> list = result.getList();
        if (vod == null || TextUtils.isEmpty(vod.getSiteKey()) || list.isEmpty()) return;
        String key = vod.getSiteKey();
        if (!mSiteVods.containsKey(key)) {
            mSiteVods.put(key, new ArrayList<>());
            mChips.add(new Chip(key, vod.getSiteName()));
            mChipAdapter.notifyItemInserted(mChips.size() - 1);
        }
        mSiteVods.get(key).addAll(list);
        mAllVods.addAll(list);
        if ("all".equals(mChipKey) || mChipKey.equals(key)) mResultAdapter.addAll(list);
        updateChipStates();
        updateResultEmpty();
    }

    private void onSearchProgress(SearchProgress progress) {
        if (progress == null || !mResultShown) return;
        boolean done = progress.finished() || progress.total() <= 0 || progress.current() >= progress.total();
        if (done) {
            mResultDone = true;
            mBinding.resultProgress.setVisibility(View.GONE);
            updateResultEmpty();
            return;
        }
        mBinding.resultProgress.setVisibility(mAllVods.isEmpty() ? View.VISIBLE : View.GONE);
        mBinding.resultProgress.setText(getString(R.string.search_progress_tips, progress.current(), progress.total()));
    }

    private void updateResultEmpty() {
        boolean empty = mResultAdapter.getItemCount() == 0;
        mBinding.resultEmpty.setText(R.string.error_empty);
        mBinding.resultEmpty.setVisibility(mResultDone && empty ? View.VISIBLE : View.GONE);
        if (mResultDone && empty) mBinding.resultProgress.setVisibility(View.GONE);
    }

    private void selectChip(String key) {
        if (key.equals(mChipKey)) return;
        mChipKey = key;
        mResultAdapter.setItems(filterVods(key), null);
        updateChipStates();
        updateResultEmpty();
    }

    /**
     * 261124 的交互：焦点在 chips 上时红胶囊跟随移动（焦点态），
     * 按下确定后该站点留下红描边（selected），焦点交给下方卡片。
     */
    private void confirmChip(String key) {
        mConfirmedKey = key;
        if (!key.equals(mChipKey)) {
            mChipKey = key;
            mResultAdapter.setItems(filterVods(key), null);
            updateResultEmpty();
        }
        updateChipStates();
        if (!focusFirst(mBinding.resultRecycler)) focusFirstChip();
        // 焦点已经离开站点行，再刷一次：这时才在选中的站点上留红线空心框
        mBinding.siteRecycler.post(this::updateChipStates);
    }

    private List<Vod> filterVods(String key) {
        if ("all".equals(key)) return new ArrayList<>(mAllVods);
        List<Vod> list = mSiteVods.get(key);
        return list == null ? new ArrayList<>() : new ArrayList<>(list);
    }

    private void updateChipStates() {
        // 焦点还在站点行里时，红胶囊跟着焦点走，选中站点不画红描边；
        // 只有焦点下移到卡片（实心胶囊消失）之后，选中的站点才留一个红线空心框。
        boolean rowFocused = mBinding.siteRecycler.hasFocus();
        for (int i = 0; i < mBinding.siteRecycler.getChildCount(); i++) {
            View child = mBinding.siteRecycler.getChildAt(i);
            int position = mBinding.siteRecycler.getChildAdapterPosition(child);
            boolean confirmed = position >= 0 && position < mChips.size() && mChips.get(position).key.equals(mConfirmedKey);
            child.setSelected(!rowFocused && confirmed);
        }
    }

    private void openVod(Vod item) {
        if (item.isFolder()) {
            VodActivity.start(this, item.getSiteKey(), Result.folder(item));
        } else {
            String pic = item.getPic() == null || item.getPic().isEmpty() ? getPic() : item.getPic();
            VideoActivity.collect(this, item.getSiteKey(), item.getId(), item.getName(), pic, getWallPic(), mBinding.keyword.getText().toString().trim());
        }
    }

    private boolean focusFirstChip() {
        int index = 0;
        for (int i = 0; i < mChips.size(); i++) {
            if (mChips.get(i).key.equals(mChipKey)) {
                index = i;
                break;
            }
        }
        final int target = index;
        View child = mBinding.siteRecycler.getChildAt(target);
        if (child == null) {
            mBinding.siteRecycler.scrollToPosition(target);
            child = mBinding.siteRecycler.getChildAt(0);
        }
        if (child != null) {
            child.requestFocus();
            return true;
        }
        return false;
    }

    private boolean handleChipKey(KeyEvent event, View item) {
        if (!KeyUtil.isUpKey(event)) return false;
        View first = mBinding.siteRecycler.getChildAt(0);
        if (first != item) return false;
        mBinding.keyword.requestFocus();
        mBinding.keyword.setSelection(mBinding.keyword.length());
        return true;
    }

    private boolean handleResultKey(KeyEvent event, View item) {
        if (KeyUtil.isUpKey(event)) return focusFirstChip();
        return false;
    }

    private class ChipAdapter extends RecyclerView.Adapter<ChipAdapter.Holder> {

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(AdapterSearchSiteBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Chip chip = mChips.get(position);
            holder.binding.text.setText(chip.name);
            // 焦点还在站点行时红胶囊跟着焦点走，选中态只留给「焦点已下移到卡片」的情况
            holder.binding.getRoot().setSelected(!mBinding.siteRecycler.hasFocus() && chip.key.equals(mConfirmedKey));
            // 焦点落到哪个站点就展示哪个站点的结果
            holder.binding.getRoot().setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) selectChip(chip.key);
                updateChipStates();
            });
            holder.binding.getRoot().setOnClickListener(v -> confirmChip(chip.key));
            holder.binding.getRoot().setOnKeyListener((v, keyCode, event) -> {
                if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    confirmChip(chip.key);
                    return true;
                }
                return false;
            });
        }

        @Override
        public int getItemCount() {
            return mChips.size();
        }

        class Holder extends RecyclerView.ViewHolder {

            private final AdapterSearchSiteBinding binding;

            Holder(AdapterSearchSiteBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }

    private static class Chip {

        private final String key;
        private final String name;

        private Chip(String key, String name) {
            this.key = key;
            this.name = name;
        }
    }

    private String getSearchSiteKey() {
        if (!mCurrentSite) return "";
        return TextUtils.isEmpty(getSiteKey()) ? getHome().getKey() : getSiteKey();
    }

    private void addScopeItem(LinearLayout parent, String text, boolean selected, Runnable action) {
        com.google.android.material.textview.MaterialTextView view = new com.google.android.material.textview.MaterialTextView(this);
        view.setText(text);
        view.setTextColor(ContextCompat.getColorStateList(this, R.color.selector_search_scope_text));
        view.setTextSize(18);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setIncludeFontPadding(false);
        view.setFocusable(true);
        view.setSelected(selected);
        view.setBackgroundResource(R.drawable.selector_search_scope_item);
        int padding = ResUtil.dp2px(20);
        view.setPadding(padding, 0, padding, 0);
        view.setOnClickListener(v -> action.run());
        int gap = ResUtil.dp2px(2);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ResUtil.dp2px(52));
        params.setMargins(gap, gap, gap, gap);
        parent.addView(view, params);
        if (selected) view.post(view::requestFocus);
    }

    private void selectCurrent(PopupWindow popup) {
        Site site = getHome();
        if (site.isEmpty() || !site.isSearchable()) {
            Notify.show(R.string.detail_site_not_searchable);
            return;
        }
        Notify.show(getString(R.string.search_scope_current_hint, site.getDisplayName()));
        selectScope(true, "", popup);
    }

    private void selectScope(boolean current, String group, PopupWindow popup) {
        mCurrentSite = current;
        mScopeGroup = group;
        popup.dismiss();
    }

    @Override
    public void showDialog() {
        SiteDialog.create().search().show(this);
    }

    @Override
    public void onRemote() {
        PushActivity.start(this, 1);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (KeyUtil.isMenuKey(event)) showDialog();
        // 不管当前有没有结果，一次返回就直接退出搜索页（原先有结果时第一次只收结果区，要按两次）
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_DOWN) {
            if (mViewModel != null) mViewModel.stopSearch();
            finish();
            return true;
        }
        if (KeyUtil.isActionDown(event) && findFocus(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    private boolean findFocus(KeyEvent event) {
        View current = getCurrentFocus();
        if (current == mBinding.keyword) return handleKeywordKey(event);
        if (current == mBinding.mic) return handleMicKey(event);
        View inKeyboard = mBinding.keyboard.findContainingItemView(current);
        View inWord = mBinding.wordRecycler.findContainingItemView(current);
        View inRecord = mBinding.recordRecycler.findContainingItemView(current);
        View inChip = mBinding.siteRecycler.findContainingItemView(current);
        View inResult = mBinding.resultRecycler.findContainingItemView(current);
        RecyclerView inHot = findHotRecycler(current);
        if (inKeyboard != null) return handleKeyboardKey(event, inKeyboard);
        if (inRecord != null) return handleRecordKey(event, inRecord);
        if (inWord != null) return handleWordKey(event, inWord);
        if (inChip != null) return handleChipKey(event, inChip);
        if (inResult != null) return handleResultKey(event, inResult);
        if (inHot != null) return handleHotWordKey(event, inHot, inHot.findContainingItemView(current));
        return false;
    }

    private View findNearestInLastRow(RecyclerView rv, int targetLeft) {
        if (rv.getChildCount() == 0) return null;
        int lastTop = rv.getChildAt(rv.getChildCount() - 1).getTop();
        View nearest = null;
        int minDist = Integer.MAX_VALUE;
        for (int i = 0; i < rv.getChildCount(); i++) {
            View child = rv.getChildAt(i);
            if (child.getTop() == lastTop) {
                int dist = Math.abs(child.getLeft() - targetLeft);
                if (dist < minDist) {
                    minDist = dist;
                    nearest = child;
                }
            }
        }
        return nearest;
    }

    private boolean isFirstRow(RecyclerView rv, View item) {
        View first = rv.getChildAt(0);
        return first != null && item.getTop() == first.getTop();
    }

    private boolean isLastRow(RecyclerView rv, View item) {
        View last = rv.getChildAt(rv.getChildCount() - 1);
        return last != null && item.getTop() == last.getTop();
    }

    private boolean isFirstInRow(RecyclerView rv, View focused) {
        int top = focused.getTop();
        int left = focused.getLeft();
        for (int i = 0; i < rv.getChildCount(); i++) {
            View child = rv.getChildAt(i);
            if (child.getTop() == top && child.getLeft() < left) return false;
        }
        return true;
    }

    private boolean isLastInRow(RecyclerView rv, View focused) {
        int top = focused.getTop();
        int right = focused.getRight();
        for (int i = 0; i < rv.getChildCount(); i++) {
            View child = rv.getChildAt(i);
            if (child.getTop() == top && child.getRight() > right) return false;
        }
        return true;
    }

    private boolean handleKeywordKey(KeyEvent event) {
        if (mResultShown && KeyUtil.isDownKey(event)) return focusFirstChip();
        if (!KeyUtil.isRightKey(event)) return false;
        if (mBinding.keyword.getSelectionEnd() < mBinding.keyword.getText().length()) return false;
        mBinding.mic.requestFocus();
        return true;
    }

    private boolean handleMicKey(KeyEvent event) {
        if (KeyUtil.isLeftKey(event)) {
            mBinding.keyword.requestFocus();
            mBinding.keyword.setSelection(mBinding.keyword.length());
            return true;
        }
        if (KeyUtil.isRightKey(event)) {
            boolean hasRecord = mBinding.recordLayout.getVisibility() == View.VISIBLE;
            return hasRecord ? focusFirst(mBinding.recordRecycler) : focusFirstWord();
        }
        return false;
    }

    private boolean handleKeyboardKey(KeyEvent event, View item) {
        if (KeyUtil.isUpKey(event) && isFirstRow(mBinding.keyboard, item)) {
            mBinding.keyword.requestFocus();
            return true;
        }
        if (KeyUtil.isLeftKey(event) && isFirstInRow(mBinding.keyboard, item)) return true;
        // 键盘最后一行再按下：有结果就直接跳到站点行（红胶囊落过去），没结果才吃掉按键
        if (KeyUtil.isDownKey(event) && isLastRow(mBinding.keyboard, item)) {
            return mResultShown ? focusFirstChip() : true;
        }
        return false;
    }

    private boolean handleWordKey(KeyEvent event, View item) {
        if (KeyUtil.isRightKey(event)) return isLastInRow(mBinding.wordRecycler, item);
        // 建议区最后一行再按下：有结果就跳到站点行
        if (KeyUtil.isDownKey(event) && isLastRow(mBinding.wordRecycler, item)) {
            return mResultShown ? focusFirstChip() : true;
        }
        if (KeyUtil.isUpKey(event) && isFirstRow(mBinding.wordRecycler, item)) {
            if (mBinding.recordLayout.getVisibility() == View.VISIBLE) {
                View child = findNearestInLastRow(mBinding.recordRecycler, item.getLeft());
                if (child != null) {
                    mBinding.scroll.smoothScrollTo(0, 0);
                    child.requestFocus();
                    return true;
                }
            }
            return true;
        }
        return false;
    }

    private boolean handleHotWordKey(KeyEvent event, RecyclerView recyclerView, View item) {
        if (KeyUtil.isRightKey(event)) return isLastInRow(recyclerView, item);
        if (KeyUtil.isDownKey(event) && isLastRow(recyclerView, item)) {
            RecyclerView next = findHotRecycler(recyclerView, 1);
            return next == null || focusFirst(next);
        }
        if (KeyUtil.isUpKey(event) && isFirstRow(recyclerView, item)) {
            RecyclerView prev = findHotRecycler(recyclerView, -1);
            if (prev != null) {
                View child = findNearestInLastRow(prev, item.getLeft());
                if (child != null) {
                    child.requestFocus();
                    return true;
                }
                return focusFirst(prev);
            }
            if (mBinding.recordLayout.getVisibility() == View.VISIBLE) {
                View child = findNearestInLastRow(mBinding.recordRecycler, item.getLeft());
                if (child != null) {
                    mBinding.scroll.smoothScrollTo(0, 0);
                    child.requestFocus();
                    return true;
                }
            }
            return true;
        }
        return false;
    }

    private boolean handleRecordKey(KeyEvent event, View item) {
        if (KeyUtil.isRightKey(event)) return isLastInRow(mBinding.recordRecycler, item);
        if (KeyUtil.isUpKey(event)) return isFirstRow(mBinding.recordRecycler, item);
        if (KeyUtil.isDownKey(event) && isLastRow(mBinding.recordRecycler, item)) return focusFirstWord();
        return false;
    }

    private RecyclerView findHotRecycler(View current) {
        for (RecyclerView recyclerView : getHotRecyclers()) {
            if (recyclerView.findContainingItemView(current) != null) return recyclerView;
        }
        return null;
    }

    private RecyclerView findHotRecycler(RecyclerView current, int direction) {
        RecyclerView[] recyclers = getHotRecyclers();
        for (int i = 0; i < recyclers.length; i++) {
            if (recyclers[i] != current) continue;
            for (int j = i + direction; j >= 0 && j < recyclers.length; j += direction) {
                if (recyclers[j].getChildCount() > 0) return recyclers[j];
            }
        }
        return null;
    }

    private RecyclerView[] getHotRecyclers() {
        return new RecyclerView[]{mBinding.hotTvRecycler, mBinding.hotMovieRecycler, mBinding.hotVarietyRecycler};
    }

    private boolean focusFirstWord() {
        if (mBinding.hotGroup.getVisibility() != View.VISIBLE) return focusFirst(mBinding.wordRecycler);
        for (RecyclerView recyclerView : getHotRecyclers()) {
            if (focusFirst(recyclerView)) return true;
        }
        return false;
    }

    private boolean focusFirst(RecyclerView rv) {
        View child = rv.getChildAt(0);
        if (child == null) return false;
        child.requestFocus();
        return true;
    }

    private interface HotSaver {

        void save(String result);
    }

    @Override
    protected void onPause() {
        super.onPause();
        mBinding.mic.setFocusable(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        mBinding.mic.setVisibility(View.VISIBLE);
        mBinding.mic.setFocusable(true);
        mBinding.keyword.setCursorVisible(false);
        if (mResultShown) {
            boolean restored = mConfirmedKey != null && focusFirst(mBinding.resultRecycler);
            if (!restored) mBinding.siteRecycler.post(this::focusFirstChip);
        } else {
            mBinding.keyword.requestFocus();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
    }
}
