package com.fongmi.android.tv.ui.fragment;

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
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.Target;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.ActivityHistoryBinding;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.theme.WebHtvAlertDialogBuilder;
import com.fongmi.android.tv.ui.activity.HistoryActivity;
import com.fongmi.android.tv.ui.activity.HistoryResumeCoordinator;
import com.fongmi.android.tv.ui.activity.HomeActivity;
import com.fongmi.android.tv.ui.activity.HomeV2Activity;
import com.fongmi.android.tv.ui.activity.DetailActivity;
import com.fongmi.android.tv.ui.activity.TmdbDetailActivity;
import com.fongmi.android.tv.ui.activity.ViewingReportActivity;
import com.fongmi.android.tv.ui.adapter.HistoryAdapter;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.custom.FocusRestorer;
import com.fongmi.android.tv.ui.dialog.TmdbMatchDialog;
import com.fongmi.android.tv.ui.dialog.ViewingReportRangeDialog;
import com.fongmi.android.tv.utils.HeroArtworkResolver;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.TmdbImageSelector;
import com.fongmi.android.tv.utils.TmdbManualMatch;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 观看历史（内容与 {@link HistoryActivity} 一致），额外支持「内嵌」模式：
 * 作为首页的快速历史面板贴在 navBar 下面显示，顶部菜单栏仍归首页所有。
 *
 * <p>内嵌时：左上角集数文字下移到小房子/时钟图标正下方，卡片行的上键先回菜单行；
 * 其余行为（hero、进度、删除、TMDB 手动匹配、点卡续播）与独立历史页完全相同。
 */
public class HistoryFragment extends BaseFragment implements HistoryAdapter.OnClickListener {

    private static final int POSTER_CARD_DELAY = 600;

    private static final Pattern EPISODE_PATTERN = Pattern.compile("第\\s*(\\d+)\\s*[集话話期]");

    /** 快速历史里集数文字要让开顶部菜单栏（64dp）再留一点行距。 */
    private static final int EMBEDDED_SITE_TOP = 64;
    private static final int SITE_MARGIN = 24;

    private ActivityHistoryBinding mBinding;
    private HistoryAdapter mAdapter;
    private final FocusRestorer mFocusRestorer = new FocusRestorer();
    private final HeroArtworkResolver mResolver = new HeroArtworkResolver();
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private String mHeroKey = "";
    private int mHeroPosition = RecyclerView.NO_POSITION;
    private Runnable mPosterCardTask;
    private boolean mEmbedded;
    private boolean mStarted;

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = ActivityHistoryBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        setEmptyContent();
        setRecyclerView();
        getHistory();
        mBinding.deleteIcon.setOnClickListener(v -> onDelete());
        mBinding.reportIcon.setOnClickListener(v -> onReport());
        mBinding.btnResume.setOnClickListener(v -> {
            int position = mHeroPosition;
            if (position >= 0 && position < mAdapter.getItemCount()) onResumeDetail(mAdapter.getItem(position));
        });
    }

    /** 是否作为首页的内嵌面板（快速历史）。 */
    public void setEmbedded(boolean embedded) {
        mEmbedded = embedded;
        applySiteMargin();
        if (mBinding != null) mBinding.historyRecycler.setNextFocusUpId(embedded ? R.id.navRecycler : View.NO_ID);
    }

    /** 快速历史里集数文字隐藏（用户要求），独立页才显示。 */
    private void applySiteMargin() {
        if (mBinding == null) return;
        ViewGroup.LayoutParams raw = mBinding.pageSite.getLayoutParams();
        if (!(raw instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
        lp.gravity = Gravity.START | Gravity.TOP;
        lp.topMargin = ResUtil.dp2px(mEmbedded ? EMBEDDED_SITE_TOP : SITE_MARGIN);
        lp.leftMargin = ResUtil.dp2px(SITE_MARGIN);
        lp.rightMargin = ResUtil.dp2px(SITE_MARGIN);
        lp.bottomMargin = 0;
        mBinding.pageSite.setLayoutParams(lp);
        if (mEmbedded) mBinding.pageSite.setVisibility(View.GONE);
    }

    /** 面板被显示 / 数据可能过期时调一次。 */
    public void onShown() {
        if (mBinding == null) return;
        getHistory();
        requestListFocus();
    }

    /** 让第一张卡拿到焦点（快速历史进入时用）。 */
    public void requestListFocus() {
        if (mBinding == null) return;
        mBinding.historyRecycler.post(() -> {
            if (mBinding == null || isActive()) return;
            if (mBinding.historyRecycler.getChildCount() == 0) {
                mBinding.historyRecycler.requestFocus();
                return;
            }
            View first = mBinding.historyRecycler.getChildAt(0);
            if (first != null) first.requestFocus();
        });
    }

    /** 焦点是否在历史卡片行里（宿主判断按键去向用）。 */
    public boolean isListFocused() {
        return mBinding != null && focusInside(mBinding.historyRecycler);
    }

    public boolean isDeleteMode() {
        return mAdapter != null && mAdapter.isDelete();
    }

    public void cancelDelete() {
        if (isDeleteMode()) mAdapter.setDelete(false);
    }

    /** 快速历史里"查看详情"焦点：从卡片上移、从时钟下移都落到它，再往下回卡片。 */
    public boolean focusResume() {
        if (mBinding == null || mBinding.btnResume.getVisibility() != View.VISIBLE) return false;
        return mBinding.btnResume.requestFocus();
    }

    public boolean isResumeFocused() {
        return mBinding != null && focusInside(mBinding.btnResume);
    }

    /** 宿主的 dispatchKeyEvent 转发进来：面板内部的上下焦点链优先在这里消化。 */
    public boolean handleKeyEvent(KeyEvent event) {
        if (mBinding == null || mAdapter == null) return false;
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        int keyCode = event.getKeyCode();
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP && focusInside(mBinding.historyRecycler)
                && mBinding.btnResume.getVisibility() == View.VISIBLE) {
            return mBinding.btnResume.requestFocus();
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && focusInside(mBinding.btnResume)) {
            requestListFocus();
            return true;
        }
        return keyCode == KeyEvent.KEYCODE_DPAD_DOWN && focusInside(mBinding.historyRecycler) && openTmdbMatch();
    }

    private boolean isActive() {
        return !isAdded() || getActivity() == null || getActivity().isFinishing() || getActivity().isDestroyed();
    }

    @Override
    public void onStart() {
        super.onStart();
        if (!mStarted) {
            mStarted = true;
            EventBus.getDefault().register(this);
        }
    }

    @Override
    public void onStop() {
        mFocusRestorer.cancel();
        hidePosterCard();
        if (mStarted) {
            mStarted = false;
            EventBus.getDefault().unregister(this);
        }
        super.onStop();
    }

    private void setEmptyContent() {
        mBinding.progressLayout.setEmptyContent(
                R.string.history_empty_title,
                R.string.history_empty_description,
                R.string.history_empty_action,
                view -> goHome());
    }

    /** 空态主按钮：快速历史里就是退出面板回首页，独立页则跳首页。 */
    private void goHome() {
        if (mEmbedded && getActivity() instanceof HomeV2Activity) {
            ((HomeV2Activity) getActivity()).exitQuickHistory();
            return;
        }
        if (getContext() == null) return;
        startActivity(new Intent(getContext(), HomeActivity.class).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    private void onReport() {
        if (getActivity() == null) return;
        ViewingReportRangeDialog.create(getActivity())
                .callback(range -> ViewingReportActivity.start(getActivity(), range))
                .show();
    }

    private void onDelete() {
        if (getActivity() == null) return;
        if (mAdapter.isDelete()) {
            new WebHtvAlertDialogBuilder(getActivity())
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
        mBinding.historyRecycler.setLayoutManager(new LinearLayoutManager(getContext(), LinearLayoutManager.HORIZONTAL, false));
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

    private void focusFirstIfIdle() {
        if (mBinding == null) return;
        mBinding.historyRecycler.post(() -> {
            if (mBinding == null || isActive()) return;
            if (mBinding.historyRecycler.getChildCount() == 0) return;
            if (mBinding.historyRecycler.hasFocus()) return;
            View first = mBinding.historyRecycler.getChildAt(0);
            if (first != null) first.requestFocus();
        });
    }

    private void getHistory() {
        if (mAdapter == null) return;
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
        if (mBinding == null || isActive() || !mBinding.historyRecycler.hasFocus()) return RecyclerView.NO_POSITION;
        View focus = mBinding.historyRecycler.getFocusedChild();
        return focus == null ? RecyclerView.NO_POSITION : mBinding.historyRecycler.getChildAdapterPosition(focus);
    }

    private void restoreFocus(int position) {
        if (mBinding == null || isActive()) return;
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
        TmdbItem manual = TmdbManualMatch.find(item.getSiteKey(), item.getVodId(), item.getVodName());
        if (manual != null) {
            mResolver.resolve(manual, item.getVodName(), info -> {
                if (isActive() || !key.equals(mHeroKey)) return;
                applyHero(item, info);
            });
            return;
        }
        mResolver.resolve(item.getVodName(), parseYear(item.getYear()), info -> {
            if (isActive() || !key.equals(mHeroKey)) return;
            applyHero(item, info);
        });
    }

    private void applyHero(History item, HeroArtworkResolver.HeroInfo info) {
        if (info == null || mBinding == null) return;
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
            if (getContext() != null) Glide.with(getContext()).load(info.logo).dontAnimate()
                    .override(Target.SIZE_ORIGINAL, Target.SIZE_ORIGINAL)
                    .into(mBinding.heroLogoImg);
        }
        mBinding.heroMetaText.setText(buildMeta(item, info));
        mBinding.heroMetaText.setVisibility(View.VISIBLE);
        String desc = info.overview;
        mBinding.heroDescText.setText(desc);
        mBinding.heroDescText.setVisibility(TextUtils.isEmpty(desc) ? View.INVISIBLE : View.VISIBLE);
    }

    private void showHeroName(History item) {
        if (mBinding == null) return;
        mBinding.heroLogoImg.setVisibility(View.GONE);
        if (getContext() != null) Glide.with(getContext()).clear(mBinding.heroLogoImg);
        mBinding.heroNameText.setText(item.getVodName());
        mBinding.heroNameText.setVisibility(View.VISIBLE);
    }

    private void applyHeroLogoHeight() {
        if (mBinding == null) return;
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
        ImgUtil.load(item.getVodName(), pic, mBinding.posterCardImg);
    }

    private void hidePosterCard() {
        if (mPosterCardTask != null) {
            mHandler.removeCallbacks(mPosterCardTask);
            mPosterCardTask = null;
        }
        if (mBinding != null) mBinding.posterCard.setVisibility(View.GONE);
    }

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

    private void bindEpisodeChip(History item) {
        String chip = episodeChip(item);
        mBinding.pageSite.setText(chip);
        mBinding.pageSite.setVisibility(mEmbedded || TextUtils.isEmpty(chip) ? View.GONE : View.VISIBLE);
    }

    private String episodeChip(History item) {
        int number = item.getTmdbEpisodeNumber();
        if (number > 0) return String.format(Locale.US, getString(R.string.history_episode_chip), number);
        Matcher matcher = EPISODE_PATTERN.matcher(item.getVodRemarks() == null ? "" : item.getVodRemarks());
        if (matcher.find()) return String.format(Locale.US, getString(R.string.history_episode_chip), matcher.group(1));
        return "";
    }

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
        Drawable drawable = getContext() == null ? null : ContextCompat.getDrawable(getContext(), res);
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

    private boolean focusInside(View target) {
        View view = getActivity() == null ? null : getActivity().getCurrentFocus();
        while (view != null) {
            if (view == target) return true;
            ViewParent parent = view.getParent();
            view = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private boolean openTmdbMatch() {
        if (getActivity() == null) return false;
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
            TmdbManualMatch.remember(item.getSiteKey(), item.getVodId(), item.getVodName(), tmdb);
            String cardPoster = TmdbManualMatch.posterOf(tmdb);
            int index = mAdapter.getItems().indexOf(item);
            if (index >= 0) mAdapter.notifyItemChanged(index);
            String quick = TmdbImageSelector.tierUrl(tmdb.getBackdropUrl(), "w1920");
            if (!TextUtils.isEmpty(quick)) mBinding.heroBg.loadArtwork(quick, this::hidePosterCard, null);
            if (!TextUtils.isEmpty(cardPoster) && mBinding.posterCard.getVisibility() == View.VISIBLE) showPosterCard(item, cardPoster);
            mResolver.resolve(tmdb, item.getVodName(), info -> {
                if (isActive() || !key.equals(mHeroKey)) return;
                applyHero(item, info);
            });
        }).show(getActivity());
        return true;
    }

    private void onResumeDetail(History item) {
        if (item == null || getActivity() == null) return;
        DetailActivity.start(getActivity(), item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic(), item.getVodRemarks());
    }

    @Override
    public void onItemClick(History item) {
        if (getActivity() != null) HistoryResumeCoordinator.open(getActivity(), item);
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
    public void onDestroyView() {
        mHandler.removeCallbacksAndMessages(null);
        mFocusRestorer.cancel();
        mBinding = null;
        super.onDestroyView();
    }
}
