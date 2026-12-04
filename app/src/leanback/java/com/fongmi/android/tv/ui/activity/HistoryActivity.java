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
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;

import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.ActivityHistoryBinding;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.theme.WebHtvAlertDialogBuilder;
import com.fongmi.android.tv.ui.adapter.HistoryAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.custom.FocusRestorer;
import com.fongmi.android.tv.ui.dialog.TmdbMatchDialog;
import com.fongmi.android.tv.ui.dialog.ViewingReportRangeDialog;
import com.fongmi.android.tv.utils.HeroArtworkResolver;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.TmdbManualMatch;
import com.fongmi.android.tv.utils.TmdbImageSelector;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 观看历史（对齐 5.5.6-261124 的历史页形态）。
 *
 * <p>页面结构照搬 261124：全屏剧照当底、左下角 hero 信息（logo/剧名、meta、简介、
 * 查看详情、已看进度）、底部只有一行 215dp 的卡片；焦点在卡片上换一张，hero 与背景跟着换。
 *
 * <p>与 261124 的两处差异是用户明确要求的：右上角保留两个圆钮（观影报告 + 删除），
 * 卡片左上站点标沿用搜索页小卡片的半透明胶囊样式；卡内不再显示已看时长和进度条。
 */
public class HistoryActivity extends BaseActivity implements HistoryAdapter.OnClickListener {

    /** 剧照迟迟不回来时，先露出右上竖海报兜底的等待时长。 */
    private static final int POSTER_CARD_DELAY = 600;

    private static final Pattern EPISODE_PATTERN = Pattern.compile("第\\s*(\\d+)\\s*[集话話期]");

    private ActivityHistoryBinding mBinding;
    private HistoryAdapter mAdapter;
    private final FocusRestorer mFocusRestorer = new FocusRestorer();
    private final HeroArtworkResolver mResolver = new HeroArtworkResolver();
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private String mHeroKey = "";
    /** hero 区当前展示的条目下标：焦点移到「查看详情」后列表已失焦，按钮要靠它找回是哪一部。 */
    private int mHeroPosition = RecyclerView.NO_POSITION;
    private Runnable mPosterCardTask;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, HistoryActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityHistoryBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        setEmptyContent();
        setRecyclerView();
        getHistory();
        mBinding.deleteIcon.setOnClickListener(v -> onDelete());
        mBinding.reportIcon.setOnClickListener(v -> onReport());
        mBinding.btnResume.setOnClickListener(v -> {
            // 焦点已经在按钮上时列表不再持有焦点，用 hero 记着的下标而不是 focusedPosition()
            int position = mHeroPosition;
            if (position >= 0 && position < mAdapter.getItemCount()) onResumeDetail(mAdapter.getItem(position));
        });
    }

    /**
     * 空态内容：设计文档 §9.9 要求「标题 + 解释 + 一个主动作」。
     */
    private void setEmptyContent() {
        mBinding.progressLayout.setEmptyContent(
                R.string.history_empty_title,
                R.string.history_empty_description,
                R.string.history_empty_action,
                view -> goHome());
    }

    /** 空态主按钮：回点播首页去挑一部。与收藏页/播放页的回首页写法一致。 */
    private void goHome() {
        startActivity(new Intent(this, HomeActivity.class).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    private void onReport() {
        ViewingReportRangeDialog.create(this)
                .callback(range -> ViewingReportActivity.start(this, range))
                .show();
    }

    private void onDelete() {
        if (mAdapter.isDelete()) {
            new WebHtvAlertDialogBuilder(this)
                    .setTitle(R.string.dialog_delete_record)
                    .setMessage(Setting.isGlobalHistoryEnabled() ? R.string.dialog_delete_global_history : R.string.dialog_delete_history)
                    .setNegativeButton(R.string.dialog_negative, null)
                    .setPositiveButton(R.string.dialog_positive, (dialog, which) -> mAdapter.clear())
                    .show();
        } else if (mAdapter.getItemCount() > 0) {
            mAdapter.setDelete(true);
        }
    }

    private void setRecyclerView() {
        mBinding.historyRecycler.setHasFixedSize(false);
        mBinding.historyRecycler.setItemAnimator(null);
        mBinding.historyRecycler.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        // 卡片间距写死 16dp、首张不留左边距：与 261124 的 setHorizontalSpacing(16dp) 一致
        mBinding.historyRecycler.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(android.graphics.Rect outRect, View view, RecyclerView parent, RecyclerView.State state) {
                int position = parent.getChildAdapterPosition(view);
                outRect.left = position <= 0 ? 0 : ResUtil.dp2px(16);
            }
        });
        mBinding.historyRecycler.setAdapter(mAdapter = new HistoryAdapter(this));
        mAdapter.setOnCountChanged(count -> {
            mBinding.progressLayout.showContent(true, count);
            if (count > 0) focusFirstIfIdle();
        });
    }

    /** 进页/刷新后让首张卡拿到焦点，hero 才有内容可显示（261124 同样一进页面就聚焦首卡）。 */
    private void focusFirstIfIdle() {
        mBinding.historyRecycler.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (mBinding.historyRecycler.getChildCount() == 0) return;
            if (mBinding.historyRecycler.hasFocus()) return;
            View first = mBinding.historyRecycler.getChildAt(0);
            if (first != null) first.requestFocus();
        });
    }

    private void getHistory() {
        int position = focusedPosition();
        History focused = position < 0 || position >= mAdapter.getItemCount() ? null : mAdapter.getItem(position);
        mAdapter.setItems(History.getForDisplay(), () -> {
            if (mAdapter.getItemCount() == 0) mAdapter.setDelete(false);
            else if (focused != null) restoreFocus(reposition(focused, position));
        });
    }

    private int reposition(History focused, int position) {
        int found = mAdapter.getItems().indexOf(focused);
        if (found >= 0) return found;
        return FocusRestorer.nextPosition(position, mAdapter.getItemCount(), 1);
    }

    private int focusedPosition() {
        if (isFinishing() || isDestroyed() || !mBinding.historyRecycler.hasFocus()) return RecyclerView.NO_POSITION;
        View focus = mBinding.historyRecycler.getFocusedChild();
        return focus == null ? RecyclerView.NO_POSITION : mBinding.historyRecycler.getChildAdapterPosition(focus);
    }

    private void restoreFocus(int position) {
        if (isFinishing() || isDestroyed()) return;
        mFocusRestorer.restore(mBinding.historyRecycler, position);
    }

    // ---------------- hero ----------------

    @Override
    public void onItemFocus(History item, int position) {
        updateHero(item, position);
    }

    private void updateHero(History item, int position) {
        if (item == null || mBinding == null) return;
        String key = item.getVodName() + "|" + item.getSiteKey() + "|" + position;
        mHeroKey = key;
        mHeroPosition = position;
        hidePosterCard();
        // 261124 不在切卡时先铺站点竖图：上一张剧照原地留着，等 TMDB 横版剧照回来再交叉淡入，
        // 这样切卡过程中整屏画面不会先转黑、也不会先闪一下竖海报。
        if (!mBinding.heroBg.hasArtwork()) showPosterCard(item, TmdbManualMatch.posterOf(TmdbManualMatch.find(item.getSiteKey(), item.getVodId(), item.getVodName())));
        bindEpisodeChip(item);
        mBinding.heroNameText.setText(item.getVodName());
        mBinding.heroNameText.setVisibility(View.VISIBLE);
        mBinding.heroLogoImg.setVisibility(View.GONE);
        mBinding.heroMetaText.setText(buildMeta(item, null));
        mBinding.heroMetaText.setVisibility(View.VISIBLE);
        mBinding.heroDescText.setVisibility(View.INVISIBLE);
        mBinding.btnResume.setVisibility(View.VISIBLE);
        bindProgress(item);
        // 手动选过 TMDB 候选的条目，hero 直接按那条候选取图/logo/简介/评分；
        // 按剧名自动匹配会把用户的选择覆盖掉（切一张卡再切回来就"变回以前的样子"）
        TmdbItem manual = TmdbManualMatch.find(item.getSiteKey(), item.getVodId(), item.getVodName());
        if (manual != null) {
            mResolver.resolve(manual, item.getVodName(), info -> {
                if (isFinishing() || isDestroyed() || !key.equals(mHeroKey)) return;
                applyHero(item, info);
            });
            return;
        }
        mResolver.resolve(item.getVodName(), parseYear(item.getYear()), info -> {
            if (isFinishing() || isDestroyed() || !key.equals(mHeroKey)) return;
            applyHero(item, info);
        });
    }

    /** TMDB 信息到手：换剧照、补 logo 与简介、补评分。与首页 applyHero 同一套口径。 */
    private void applyHero(History item, HeroArtworkResolver.HeroInfo info) {
        if (info == null) return;
        if (!TextUtils.isEmpty(info.backdrop)) {
            // 剧照铺上去才收竖海报；加载失败/被判成竖图时继续用竖海报兜底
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
                    .into(mBinding.heroLogoImg);
        }
        mBinding.heroMetaText.setText(buildMeta(item, info));
        mBinding.heroMetaText.setVisibility(View.VISIBLE);
        String desc = info.overview;
        mBinding.heroDescText.setText(desc);
        mBinding.heroDescText.setVisibility(TextUtils.isEmpty(desc) ? View.INVISIBLE : View.VISIBLE);
    }

    private void showHeroName(History item) {
        mBinding.heroLogoImg.setVisibility(View.GONE);
        com.bumptech.glide.Glide.with(this).clear(mBinding.heroLogoImg);
        mBinding.heroNameText.setText(item.getVodName());
        mBinding.heroNameText.setVisibility(View.VISIBLE);
    }

    /** 与首页同一套口径：logo 高按屏高 22%、宽封顶 min(540dp, 屏宽 32%)。 */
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

    private void showPosterCard(History item, String tmdbPoster) {
        String pic = TextUtils.isEmpty(tmdbPoster) ? item.getVodPic() : tmdbPoster;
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

    /**
     * 剧照兜底：只有在这张横版剧照迟迟没铺上屏时才露右上竖海报。
     *
     * 以前是不管三七二十一 260ms 后先清图再摆竖海报，结果剧照早就铺好了又被打回去，
     * 上层 hidePosterCard 和这个定时任务来回打架——这就是"剧照出现了、竖海报还在"的那个 bug。
     */
    private void schedulePosterCardFallback(History item, HeroArtworkResolver.HeroInfo info) {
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

    /** 左上角集数胶囊：优先用记录里的集号，其次从站点备注里抠「第N集」。 */
    private void bindEpisodeChip(History item) {
        String chip = episodeChip(item);
        mBinding.pageSite.setText(chip);
        mBinding.pageSite.setVisibility(TextUtils.isEmpty(chip) ? View.GONE : View.VISIBLE);
    }

    private String episodeChip(History item) {
        int number = item.getTmdbEpisodeNumber();
        if (number > 0) return String.format(Locale.US, getString(R.string.history_episode_chip), number);
        Matcher matcher = EPISODE_PATTERN.matcher(item.getVodRemarks() == null ? "" : item.getVodRemarks());
        if (matcher.find()) return String.format(Locale.US, getString(R.string.history_episode_chip), matcher.group(1));
        return "";
    }

    /** 进度组：集号 + 「已看 / 总长」+ 2dp 进度条。 */
    private void bindProgress(History item) {
        long duration = Math.max(0, item.getDuration());
        long position = Math.max(0, Math.min(item.getPosition(), duration));
        if (duration <= 0) {
            mBinding.progressGroup.setVisibility(View.GONE);
            return;
        }
        mBinding.progressGroup.setVisibility(View.VISIBLE);
        int number = item.getTmdbEpisodeNumber();
        mBinding.progressEpisode.setText(number > 0 ? String.format(Locale.US, "E%d", number) : "");
        mBinding.progressEpisode.setVisibility(number > 0 ? View.VISIBLE : View.GONE);
        mBinding.progressTotal.setText(String.format(Locale.US, "%s / %s", formatTime(position), formatTime(duration)));
        float ratio = (float) position / (float) duration;
        mBinding.progressBarFill.post(() -> {
            if (mBinding == null) return;
            int width = mBinding.progressGroup.getWidth();
            if (width <= 0) width = ResUtil.dp2px(200);
            mBinding.progressBarFill.getLayoutParams().width = Math.max(0, Math.round(width * Math.min(1f, ratio)));
            mBinding.progressBarFill.requestLayout();
        });
    }

    private String formatTime(long millis) {
        long totalSecond = millis / 1000;
        long hour = totalSecond / 3600;
        long minute = (totalSecond % 3600) / 60;
        long second = totalSecond % 60;
        if (hour > 0) return String.format(Locale.US, "%d:%02d:%02d", hour, minute, second);
        return String.format(Locale.US, "%d:%02d", minute, second);
    }

    /** meta 行：年份 · 集数 · 类型 · TMDB 评分 · 豆瓣评分（评分带图标，与首页同一套画法）。 */
    private CharSequence buildMeta(History item, HeroArtworkResolver.HeroInfo info) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        String year = info != null && !TextUtils.isEmpty(info.date)
                ? info.date.substring(0, Math.min(4, info.date.length())) : item.getYear();
        appendPart(sb, year);
        String episodes = info == null ? "" : info.episodesText;
        if (TextUtils.isEmpty(episodes)) episodes = episodesFromRemarks(item.getVodRemarks());
        appendPart(sb, episodes);
        String type = item.getTypeName();
        if (TextUtils.isEmpty(type) && info != null) type = info.genre;
        appendPart(sb, type);
        if (info != null && info.vote > 0) appendScore(sb, R.drawable.ic_tmdb_logo, info.vote);
        if (info != null && info.douban > 0) appendScore(sb, R.drawable.ic_douban_dou, info.douban);
        return sb;
    }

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

    // ---------------- 交互 ----------------

    /**
     * 与首页同口径：卡片行有焦点时按方向下键，弹出 TMDB 手动匹配弹窗，选中候选用它重取 hero。
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN
                && event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN
                && focusInside(mBinding.historyRecycler) && openTmdbMatch()) return true;
        return super.dispatchKeyEvent(event);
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

    private boolean openTmdbMatch() {
        int position = mHeroPosition;
        if (position < 0 || position >= mAdapter.getItemCount()) return false;
        History item = mAdapter.getItem(position);
        if (item == null || TextUtils.isEmpty(item.getVodName())) return false;
        Vod vod = new Vod();
        vod.setName(item.getVodName());
        vod.setId(item.getVodId());
        vod.setPic(item.getVodPic());
        TmdbMatchDialog.create().vod(vod).listener((v, tmdb, season) -> {
            if (tmdb == null || mBinding == null) return;
            final String key = mHeroKey;
            // 手动选择落盘：切卡片 / 退出重进之后 hero 与卡片仍按这条候选走
            TmdbManualMatch.remember(item.getSiteKey(), item.getVodId(), item.getVodName(), tmdb);
            String cardPoster = TmdbManualMatch.posterOf(tmdb);
            // 列表卡片的海报和右上 TMDB 小字都从这条选择派生，立刻重绑这张卡
            int index = mAdapter.getItems().indexOf(item);
            if (index >= 0) mAdapter.notifyItemChanged(index);
            // 选完候选先把这张横版剧照铺上，detail（logo/简介/评分）回来再整体刷新
            String quick = TmdbImageSelector.tierUrl(tmdb.getBackdropUrl(), "w1920");
            if (!TextUtils.isEmpty(quick)) mBinding.heroBg.loadArtwork(quick, this::hidePosterCard, null);
            // 小卡片正显示时立刻换成候选的竖版海报，跟大海报一起换
            if (!TextUtils.isEmpty(cardPoster) && mBinding.posterCard.getVisibility() == View.VISIBLE) showPosterCard(item, cardPoster);
            mResolver.resolve(tmdb, item.getVodName(), info -> {
                if (isFinishing() || isDestroyed() || !key.equals(mHeroKey)) return;
                applyHero(item, info);
            });
        }).show(this);
        return true;
    }

    /** 「查看详情」：与 261124 一致，进这部剧的详情页（带来源站点与记录信息）。 */
    private void onResumeDetail(History item) {
        if (item == null) return;
        DetailActivity.start(this, item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic(), item.getVodRemarks());
    }

    @Override
    public void onItemClick(History item) {
        HistoryResumeCoordinator.open(this, item);
    }

    @Override
    public void onItemDelete(History item, int position) {
        int target = position >= 0 ? position : focusedPosition();
        mAdapter.remove(item.deleteDisplayItem(), () -> {
            if (mAdapter.getItemCount() == 0) mAdapter.setDelete(false);
            else restoreFocus(FocusRestorer.nextPosition(target, mAdapter.getItemCount(), 1));
        });
    }

    @Override
    public boolean onLongClick() {
        mFocusRestorer.cancel();
        mAdapter.setDelete(!mAdapter.isDelete());
        return true;
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        if (event.isVod() && mAdapter != null) mAdapter.notifyDataSetChanged();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        if (event.getType() == RefreshEvent.Type.HISTORY) getHistory();
    }

    @Override
    protected void onStop() {
        mFocusRestorer.cancel();
        hidePosterCard();
        super.onStop();
    }

    @Override
    protected void onBackInvoked() {
        mFocusRestorer.cancel();
        if (mAdapter.isDelete()) mAdapter.setDelete(false);
        else super.onBackInvoked();
    }
}
