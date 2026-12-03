package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;
import androidx.leanback.widget.HorizontalGridView;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.SiteApi;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.ActivityDetailBinding;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.fongmi.android.tv.utils.HeroArtworkResolver;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Task;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 261124 详情页移植：剧照 hero + logo + 简介 + 播放/收藏/剧圈按钮 + 播放线路 + 选集网格。
 * 首页/分类/收藏/搜索/历史点卡片都先进这里，点播放或集数再交给 VideoActivity 起播。
 */
public class DetailActivity extends BaseActivity {

    private static final int PAGE_SIZE = 24;

    public static void start(Activity activity, String key, String id, String name, String pic, String mark) {
        if (activity == null || TextUtils.isEmpty(key) || TextUtils.isEmpty(id)) return;
        Intent intent = new Intent(activity, DetailActivity.class);
        intent.putExtra("key", key);
        intent.putExtra("id", id);
        intent.putExtra("name", name);
        intent.putExtra("pic", pic);
        intent.putExtra("mark", mark);
        activity.startActivity(intent);
    }

    private ActivityDetailBinding mBinding;
    private final HeroArtworkResolver mResolver = new HeroArtworkResolver();
    private final List<Flag> mFlags = new ArrayList<>();

    private String mKey;
    private String mId;
    private String mName;
    private String mPic;
    private String mMark;

    private Vod mVod;
    private Flag mFlag;
    private int mPage = 0;
    private boolean mRawName = false;
    private boolean mReverse = false;
    private boolean mWide = false;
    private boolean mFallbackTried = false;

    private FlagAdapter mFlagAdapter;
    private EpisodeAdapter mEpisodeAdapter;
    private SegmentAdapter mSegmentAdapter;

    @Override
    protected ViewBinding getBinding() {
        if (mBinding == null) mBinding = ActivityDetailBinding.inflate(getLayoutInflater());
        return mBinding;
    }

    @Override
    protected boolean customWall() {
        return false;
    }

    @Override
    protected void initView(android.os.Bundle savedInstanceState) {
        mKey = safe(getIntent().getStringExtra("key"));
        mId = safe(getIntent().getStringExtra("id"));
        mName = safe(getIntent().getStringExtra("name"));
        mPic = safe(getIntent().getStringExtra("pic"));
        mMark = safe(getIntent().getStringExtra("mark"));

        initGrids();
        initButtons();

        if (!TextUtils.isEmpty(mName)) mBinding.heroNameText.setText(mName);
        mBinding.heroNameText.setVisibility(TextUtils.isEmpty(mPic) ? View.VISIBLE : View.GONE);
        if (!TextUtils.isEmpty(mPic)) ImgUtil.load(mName, mPic, mBinding.heroBg, true);
        if (!TextUtils.isEmpty(mMark)) {
            mBinding.meta.setText(mMark);
            mBinding.meta.setVisibility(View.VISIBLE);
        }
        updateKeepIcon();
        loadDetail();
        loadHero(parseYear(null));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mEpisodeAdapter != null) mEpisodeAdapter.notifyDataSetChanged();
        if (mBinding != null) updateKeepIcon();
    }

    @Override
    protected void initEvent() {
        mBinding.play.setOnClickListener(v -> onPlay());
        mBinding.keep.setOnClickListener(v -> onKeep());
        mBinding.change.setOnClickListener(v -> onChange());
    }

    private void initGrids() {
        mBinding.flag.setAdapter(mFlagAdapter = new FlagAdapter());
        mBinding.flag.addItemDecoration(new SpaceItemDecoration(10));
        mBinding.segment.setAdapter(mSegmentAdapter = new SegmentAdapter());
        mBinding.segment.addItemDecoration(new SpaceItemDecoration(8));
        mBinding.episode.setLayoutManager(new GridLayoutManager(this, 8));
        mBinding.episode.setAdapter(mEpisodeAdapter = new EpisodeAdapter());
    }

    private void initButtons() {
        // 261124：播放/收藏/剧圈 三个按钮左右互通，向下落到线路
        mBinding.play.setNextFocusRightId(R.id.keep);
        mBinding.keep.setNextFocusLeftId(R.id.play);
        mBinding.keep.setNextFocusRightId(R.id.change);
        mBinding.change.setNextFocusLeftId(R.id.keep);
        mBinding.play.setNextFocusDownId(R.id.flag);
        mBinding.keep.setNextFocusDownId(R.id.flag);
        mBinding.change.setNextFocusDownId(R.id.flag);
        mBinding.flag.setNextFocusUpId(R.id.play);
        mBinding.flag.setNextFocusDownId(R.id.segment);
        mBinding.segment.setNextFocusUpId(R.id.flag);
        mBinding.segment.setNextFocusDownId(R.id.episode);
        mBinding.episode.setNextFocusUpId(R.id.segment);
    }

    private void loadDetail() {
        Task.execute(() -> {
            try {
                Result result = SiteApi.detailContent(mKey, mId, false);
                Vod vod = result == null ? null : result.getVod();
                if (vod == null) throw new IllegalStateException("empty detail");
                App.post(() -> bindVod(vod));
            } catch (Throwable e) {
                App.post(() -> Notify.show(TextUtils.isEmpty(e.getMessage()) ? "详情加载失败" : e.getMessage()));
            }
        });
    }

    private void loadHero(int year) {
        if (TextUtils.isEmpty(mName)) return;
        mResolver.resolve(mName, year, info -> App.post(() -> applyHero(info)));
    }

    private void bindVod(Vod vod) {
        if (isFinishing() || vod == null) return;
        mVod = vod;
        if (!TextUtils.isEmpty(vod.getName())) mName = vod.getName();
        if (!TextUtils.isEmpty(vod.getPic())) mPic = vod.getPic();
        mBinding.meta.setText(buildMeta(vod, null));
        mBinding.meta.setVisibility(View.VISIBLE);
        if (!TextUtils.isEmpty(vod.getContent())) {
            mBinding.desc.setText(vod.getContent());
            mBinding.desc.setVisibility(View.VISIBLE);
        }
        if (TextUtils.isEmpty(mBinding.heroNameText.getText())) mBinding.heroNameText.setText(mName);
        if (mBinding.heroLogoImg.getVisibility() != View.VISIBLE) mBinding.heroNameText.setVisibility(View.VISIBLE);
        bindFlags(vod.getFlags());
        updateKeepIcon();
        loadHero(parseYear(vod.getYear()));
    }

    private void applyHero(HeroArtworkResolver.HeroInfo info) {
        if (isFinishing() || info == null) return;
        String backdrop = TextUtils.isEmpty(info.backdrop) ? mPic : info.backdrop;
        if (!TextUtils.isEmpty(backdrop)) ImgUtil.load(mName, backdrop, mBinding.heroBg, true);
        if (TextUtils.isEmpty(info.logo)) {
            mBinding.heroLogoImg.setVisibility(View.GONE);
            Glide.with(this).clear(mBinding.heroLogoImg);
            mBinding.heroNameText.setText(mName);
            mBinding.heroNameText.setVisibility(View.VISIBLE);
        } else {
            mBinding.heroNameText.setVisibility(View.GONE);
            mBinding.heroLogoImg.setVisibility(View.VISIBLE);
            Glide.with(this).load(info.logo).dontAnimate()
                    .override(Target.SIZE_ORIGINAL, Target.SIZE_ORIGINAL)
                    .listener(new RequestListener<Drawable>() {
                        @Override
                        public boolean onLoadFailed(@Nullable GlideException e, Object model, Target<Drawable> target, boolean isFirstResource) {
                            mBinding.heroLogoImg.setVisibility(View.GONE);
                            mBinding.heroNameText.setText(mName);
                            mBinding.heroNameText.setVisibility(View.VISIBLE);
                            return false;
                        }

                        @Override
                        public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                            return false;
                        }
                    })
                    .into(mBinding.heroLogoImg);
        }
        if (mVod != null) mBinding.meta.setText(buildMeta(mVod, info));
        mBinding.meta.setVisibility(View.VISIBLE);
        String desc = TextUtils.isEmpty(info.overview) ? (mVod == null ? "" : mVod.getContent()) : info.overview;
        if (!TextUtils.isEmpty(desc)) {
            mBinding.desc.setText(desc);
            mBinding.desc.setVisibility(View.VISIBLE);
        }
    }

    private void bindFlags(List<Flag> flags) {
        mFlags.clear();
        if (flags != null) for (Flag flag : flags) if (flag != null && !flag.getEpisodes().isEmpty()) mFlags.add(flag);
        if (mFlags.isEmpty()) {
            mFlagAdapter.notifyDataSetChanged();
            mEpisodeAdapter.submit(new ArrayList<>());
            mSegmentAdapter.submit(new ArrayList<>());
            resolveFallback();
            return;
        }
        Flag wanted = findHistoryFlag();
        mFlag = wanted == null ? mFlags.get(0) : wanted;
        for (Flag flag : mFlags) flag.setSelected(flag == mFlag);
        mFlagAdapter.notifyDataSetChanged();
        mBinding.flag.setSelectedPosition(indexOf(mFlag));
        rebuildEpisodes();
    }

    /**
     * 有些站源（豆瓣聚合这类）详情只回简介、没有线路；261124 进详情总是能出线路，靠的是
     * 拿片名去别的站找同名条目再取详情。这里逐站找第一个能出集数的结果接上，页面参数随之切过去。
     */
    private void resolveFallback() {
        if (mFallbackTried || mVod == null || TextUtils.isEmpty(mName)) return;
        mFallbackTried = true;
        final String name = mName;
        Task.execute(() -> {
            List<Site> sites = new ArrayList<>();
            for (Site site : VodConfig.get().getSites()) {
                if (site == null || !site.isSearchable()) continue;
                if (TextUtils.equals(site.getKey(), mKey)) continue;
                sites.add(site);
            }
            int limit = Math.min(sites.size(), 10);
            for (int i = 0; i < limit; i++) {
                Site site = sites.get(i);
                try {
                    Result search = SiteApi.searchContent(site, name, true, "1");
                    Vod hit = pickVod(search, name);
                    if (hit == null) continue;
                    Result detail = SiteApi.detailContent(site.getKey(), hit.getId(), false);
                    Vod full = detail == null ? null : detail.getVod();
                    if (full == null || full.getFlags() == null || full.getFlags().isEmpty()) continue;
                    boolean playable = false;
                    for (Flag flag : full.getFlags()) if (!flag.getEpisodes().isEmpty()) playable = true;
                    if (!playable) continue;
                    final Vod picked = full;
                    final String key = site.getKey();
                    App.post(() -> applyFallback(key, picked));
                    return;
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private Vod pickVod(Result result, String name) {
        if (result == null || result.getList() == null) return null;
        Vod similar = null;
        for (Vod vod : result.getList()) {
            if (vod == null || TextUtils.isEmpty(vod.getId())) continue;
            if (TextUtils.equals(vod.getName(), name)) return vod;
            if (similar == null && !TextUtils.isEmpty(vod.getName()) && vod.getName().contains(name)) similar = vod;
        }
        return similar;
    }

    private void applyFallback(String key, Vod vod) {
        if (isFinishing() || vod == null) return;
        mKey = key;
        mId = vod.getId();
        mFallbackTried = true;
        bindVod(vod);
    }

    private Flag findHistoryFlag() {
        History history = History.find(historyKey());
        if (history == null || TextUtils.isEmpty(history.getVodFlag())) return null;
        for (Flag flag : mFlags) if (TextUtils.equals(flag.getFlag(), history.getVodFlag())) return flag;
        return null;
    }

    private void rebuildEpisodes() {
        List<Episode> all = selectedEpisodes();
        int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (mPage >= pages) mPage = pages - 1;
        if (mPage < 0) mPage = 0;
        mSegmentAdapter.submit(buildSegments(all.size(), pages));
        mBinding.segment.setSelectedPosition(mSegmentAdapter.selectedIndex());
        int from = mPage * PAGE_SIZE;
        int to = Math.min(all.size(), from + PAGE_SIZE);
        List<Episode> page = new ArrayList<>();
        for (int i = from; i < to; i++) {
            Episode ep = all.get(i);
            ep.setIndex(i);
            page.add(ep);
        }
        if (mReverse) java.util.Collections.reverse(page);
        mEpisodeAdapter.submit(page);
    }

    private List<Episode> selectedEpisodes() {
        if (mFlag == null || mFlag.getEpisodes() == null) return new ArrayList<>();
        return new ArrayList<>(mFlag.getEpisodes());
    }

    private List<SegmentAdapter.Item> buildSegments(int total, int pages) {
        List<SegmentAdapter.Item> items = new ArrayList<>();
        items.add(new SegmentAdapter.Item("多列", SegmentAdapter.TYPE_WIDE, mWide));
        items.add(new SegmentAdapter.Item("原始", SegmentAdapter.TYPE_RAW, mRawName));
        items.add(new SegmentAdapter.Item(mReverse ? "倒序" : "正序", SegmentAdapter.TYPE_ORDER, false));
        for (int i = 0; i < pages; i++) {
            int from = i * PAGE_SIZE + 1;
            int to = Math.min(total, (i + 1) * PAGE_SIZE);
            items.add(new SegmentAdapter.Item(from + "-" + to, SegmentAdapter.TYPE_RANGE, i == mPage));
        }
        return items;
    }

    private void onSegmentClick(SegmentAdapter.Item item) {
        switch (item.type) {
            case SegmentAdapter.TYPE_WIDE:
                mWide = !mWide;
                ((GridLayoutManager) mBinding.episode.getLayoutManager()).setSpanCount(mWide ? 12 : 8);
                rebuildEpisodes();
                break;
            case SegmentAdapter.TYPE_RAW:
                mRawName = !mRawName;
                mEpisodeAdapter.notifyDataSetChanged();
                rebuildEpisodes();
                break;
            case SegmentAdapter.TYPE_ORDER:
                mReverse = !mReverse;
                rebuildEpisodes();
                break;
            default:
                mPage = item.page;
                rebuildEpisodes();
                break;
        }
        mBinding.episode.scrollToPosition(0);
    }

    private void onFlagClick(Flag flag) {
        if (flag == null || flag == mFlag) return;
        mFlag = flag;
        for (Flag item : mFlags) item.setSelected(item == flag);
        mFlagAdapter.notifyDataSetChanged();
        mBinding.flag.setSelectedPosition(indexOf(flag));
        mPage = 0;
        rebuildEpisodes();
    }

    private int indexOf(Flag flag) {
        for (int i = 0; i < mFlags.size(); i++) if (mFlags.get(i) == flag) return i;
        return 0;
    }

    private void onPlay() {
        Episode episode = resumeEpisode();
        if (episode == null) {
            Notify.show("没有可播放的集数");
            return;
        }
        play(episode);
    }

    private Episode resumeEpisode() {
        List<Episode> episodes = selectedEpisodes();
        if (episodes.isEmpty()) return null;
        History history = History.find(historyKey());
        if (history != null && !TextUtils.isEmpty(history.getEpisodeUrl())) {
            for (Episode episode : episodes) if (TextUtils.equals(episode.getUrl(), history.getEpisodeUrl())) return episode;
        }
        return mReverse ? episodes.get(episodes.size() - 1) : episodes.get(0);
    }

    private void play(Episode episode) {
        if (episode == null || mFlag == null) return;
        String name = mName;
        VideoActivity.startDirectFull(this, mKey, mId, name, mPic, mMark, mFlag.getFlag(),
                TextUtils.isEmpty(episode.getName()) ? "" : episode.getName(), episode.getUrl());
    }

    private void onKeep() {
        String key = historyKey();
        Keep keep = Keep.find(key);
        if (keep != null) {
            keep.delete();
            Notify.show("已取消收藏");
        } else {
            if (mVod == null) {
                Notify.show("详情还没加载完，稍后再试");
                return;
            }
            Keep item = new Keep();
            item.setKey(key);
            item.setCid(VodConfig.getCid());
            item.setVodName(mName);
            item.setVodPic(mPic);
            Site site = VodConfig.get().getSite(mKey);
            item.setSiteName(site == null ? mKey : site.getDisplayName());
            item.setCreateTime(System.currentTimeMillis());
            item.save();
            Notify.show("已加入收藏");
        }
        updateKeepIcon();
    }

    private void updateKeepIcon() {
        boolean kept = Keep.find(historyKey()) != null;
        mBinding.keep.setCompoundDrawablesRelativeWithIntrinsicBounds(
                kept ? R.drawable.ic_detail_keep_on : R.drawable.ic_detail_keep_off, 0, 0, 0);
    }

    private void onChange() {
        Site site = VodConfig.get().getSite(mKey);
        String home = site == null ? "" : site.getHomePage();
        if (TextUtils.isEmpty(home)) {
            Notify.show("当前站源没有 APP 入口");
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(home)));
        } catch (Throwable e) {
            Notify.show("打开失败");
        }
    }

    private String historyKey() {
        return mKey.concat(AppDatabase.SYMBOL).concat(mId).concat(AppDatabase.SYMBOL).concat(String.valueOf(VodConfig.getCid()));
    }

    private String buildMeta(Vod vod, HeroArtworkResolver.HeroInfo info) {
        List<String> parts = new ArrayList<>();
        String year = info != null && !TextUtils.isEmpty(info.date) && info.date.length() >= 4 ? info.date.substring(0, 4) : vod.getYear();
        if (!TextUtils.isEmpty(year)) parts.add(year);
        String episodes = info == null ? "" : info.episodesText;
        if (TextUtils.isEmpty(episodes)) episodes = vod.getRemarks();
        if (!TextUtils.isEmpty(episodes)) parts.add(episodes);
        String type = vod.getTypeName();
        if (TextUtils.isEmpty(type) && info != null) type = info.genre;
        if (!TextUtils.isEmpty(type)) parts.add(type.replace(",", " / "));
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(part);
        }
        if (info != null && info.vote > 0) sb.append(sb.length() > 0 ? " · " : "").append("TMDB ").append(trimScore(info.vote));
        if (info != null && info.douban > 0) sb.append(sb.length() > 0 ? " · " : "").append("豆瓣 ").append(trimScore(info.douban));
        return sb.toString();
    }

    private String trimScore(double score) {
        return String.format(Locale.US, "%.1f", score);
    }

    private int parseYear(String year) {
        if (TextUtils.isEmpty(year)) return 0;
        try {
            return Integer.parseInt(year.length() > 4 ? year.substring(0, 4) : year);
        } catch (Throwable e) {
            return 0;
        }
    }

    private String safe(String text) {
        return text == null ? "" : text;
    }

    private String episodeLabel(Episode episode) {
        if (mRawName) {
            String name = episode.getDisplayName();
            return TextUtils.isEmpty(name) ? episode.getName() : name;
        }
        int index = Math.max(episode.getIndex(), 0) + 1;
        return String.format(Locale.CHINA, "第%02d集", index);
    }

    // ---------------- adapters ----------------

    private class FlagAdapter extends RecyclerView.Adapter<FlagAdapter.VH> {

        class VH extends RecyclerView.ViewHolder {
            final TextView text;

            VH(View itemView) {
                super(itemView);
                text = itemView.findViewById(R.id.text);
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.adapter_detail_flag, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            Flag flag = mFlags.get(position);
            holder.text.setText(flag.getShow());
            holder.text.setSelected(flag == mFlag);
            holder.text.setOnClickListener(v -> onFlagClick(flag));
        }

        @Override
        public int getItemCount() {
            return mFlags.size();
        }
    }

    private class SegmentAdapter extends RecyclerView.Adapter<SegmentAdapter.VH> {

        static final int TYPE_WIDE = 0;
        static final int TYPE_RAW = 1;
        static final int TYPE_ORDER = 2;
        static final int TYPE_RANGE = 3;

        static class Item {
            final String label;
            final int type;
            final boolean selected;
            int page;

            Item(String label, int type, boolean selected) {
                this.label = label;
                this.type = type;
                this.selected = selected;
            }
        }

        private final List<Item> items = new ArrayList<>();

        class VH extends RecyclerView.ViewHolder {
            final TextView text;

            VH(View itemView) {
                super(itemView);
                text = itemView.findViewById(R.id.text);
            }
        }

        void submit(List<Item> list) {
            items.clear();
            items.addAll(list);
            int page = 0;
            for (Item item : items) if (item.type == TYPE_RANGE) item.page = page++;
            notifyDataSetChanged();
        }

        int selectedIndex() {
            for (int i = 0; i < items.size(); i++) if (items.get(i).selected) return i;
            return 0;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.adapter_detail_segment, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            Item item = items.get(position);
            holder.text.setText(item.label);
            holder.text.setSelected(item.selected);
            holder.text.setOnClickListener(v -> onSegmentClick(item));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    private class EpisodeAdapter extends RecyclerView.Adapter<EpisodeAdapter.VH> {

        private final List<Episode> items = new ArrayList<>();

        class VH extends RecyclerView.ViewHolder {
            final TextView text;
            final ImageView playing;

            VH(View itemView) {
                super(itemView);
                text = itemView.findViewById(R.id.text);
                playing = itemView.findViewById(R.id.playing);
            }
        }

        void submit(List<Episode> list) {
            items.clear();
            items.addAll(list);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.adapter_detail_episode, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            Episode episode = items.get(position);
            holder.text.setText(episodeLabel(episode));
            holder.playing.setVisibility(View.GONE);
            History history = History.find(historyKey());
            boolean current = history != null && TextUtils.equals(history.getEpisodeUrl(), episode.getUrl());
            holder.itemView.setSelected(current);
            holder.playing.setVisibility(current ? View.VISIBLE : View.GONE);
            holder.itemView.setOnClickListener(v -> play(episode));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }
}
