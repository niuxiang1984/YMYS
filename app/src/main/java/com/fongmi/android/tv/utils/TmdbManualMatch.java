package com.fongmi.android.tv.utils;

import android.text.TextUtils;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.bean.TmdbConfig;
import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.bean.TmdbMatchCache;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.setting.Setting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 首页 / 历史 / 收藏三页共用的「手动 TMDB 匹配」记忆。
 *
 * <p>261124 的手动选择是落盘的（设置里能看到「清理 TMDB 收藏数据：需重新匹配才会恢复」）：
 * 选过候选之后，hero 的剧照/logo/简介/评分、列表卡片的海报与右上角 TMDB 小字，
 * 全部按这条选择走，切卡片、退出重进都不会退回按剧名自动猜的那一条。
 *
 * <p>这里直接复用基座已有的 {@link TmdbMatchCache#putManual}（详情页手动匹配也写它），
 * 再叠一层进程内缓存：卡片滚动时每张卡都查一次，不能每次都解析整块 JSON。
 */
public final class TmdbManualMatch {

    /** 卡片密集中查询用；容量够覆盖一两屏的列表。 */
    private static final int MEMORY_SIZE = 256;

    private static final Map<String, TmdbItem> MEMORY = Collections.synchronizedMap(new LinkedHashMap<String, TmdbItem>(MEMORY_SIZE, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, TmdbItem> eldest) {
            return size() > MEMORY_SIZE;
        }
    });

    /** 查过但确实没有手动匹配的条目，避免每帧重复解析缓存。 */
    private static final Map<String, Boolean> MISS = Collections.synchronizedMap(new LinkedHashMap<String, Boolean>(MEMORY_SIZE, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > MEMORY_SIZE;
        }
    });

    private TmdbManualMatch() {
    }

    /** 记录一次手动选择（首页/历史/收藏的「方向下键 → TMDB 匹配」都走这里）。 */
    public static void remember(String siteKey, String vodId, String sourceTitle, TmdbItem item) {
        if (item == null || item.getTmdbId() <= 0) return;
        if (TextUtils.isEmpty(siteKey) || TextUtils.isEmpty(vodId)) return;
        synchronized (Setting.class) {
            TmdbMatchCache cache = Setting.getTmdbMatchCache();
            cache.putManual(siteKey, vodId, aliases(sourceTitle), item,
                    TmdbLanguagePolicy.requestLanguage(TmdbConfig.effectiveCurrent(), Setting.getLanguage()));
            Setting.putTmdbMatchCache(cache);
        }
        TmdbItem copy = item;
        for (String alias : aliases(sourceTitle)) {
            MEMORY.put(memKey(siteKey, vodId, alias), copy);
            MISS.remove(memKey(siteKey, vodId, alias));
        }
    }

    /** 这部剧被手动选过的 TMDB 条目；没选过返回 null。 */
    public static TmdbItem find(String siteKey, String vodId, String sourceTitle) {
        if (TextUtils.isEmpty(siteKey) || TextUtils.isEmpty(vodId)) return null;
        List<String> aliases = aliases(sourceTitle);
        List<String> keys = new ArrayList<>();
        for (String alias : aliases) keys.add(memKey(siteKey, vodId, alias));
        for (String key : keys) {
            TmdbItem hit = MEMORY.get(key);
            if (hit != null) return hit;
        }
        boolean allMissed = true;
        for (String key : keys) if (!MISS.containsKey(key)) allMissed = false;
        if (allMissed) return null;
        TmdbItem found = loadFromStore(siteKey, vodId, sourceTitle);
        if (found != null) {
            for (String key : keys) {
                MEMORY.put(key, found);
                MISS.remove(key);
            }
        } else {
            for (String key : keys) MISS.put(key, Boolean.TRUE);
        }
        return found;
    }

    public static boolean isManual(String siteKey, String vodId, String sourceTitle) {
        return find(siteKey, vodId, sourceTitle) != null;
    }

    /** 卡片/小卡片要用的竖版海报（w342 档）；没有手动匹配就返回空串，由调用方回退站点图。 */
    public static String posterOf(TmdbItem item) {
        return item == null ? "" : TmdbImageSelector.posterTier(item.getPosterUrl());
    }

    public static String siteKeyOf(String key) {
        String[] parts = nullToEmpty(key).split(AppDatabase.SYMBOL);
        return parts.length > 0 ? parts[0] : "";
    }

    public static String vodIdOf(String key) {
        String[] parts = nullToEmpty(key).split(AppDatabase.SYMBOL);
        return parts.length > 1 ? parts[1] : "";
    }

    private static TmdbItem loadFromStore(String siteKey, String vodId, String sourceTitle) {
        try {
            String language = TmdbLanguagePolicy.requestLanguage(TmdbConfig.effectiveCurrent(), Setting.getLanguage());
            TmdbMatchCache cache = Setting.getTmdbMatchCache();
            TmdbItem item = cache.findManual(siteKey, vodId, sourceTitle, language);
            if (item == null && !TextUtils.isEmpty(sourceTitle)) {
                String stripped = HeroArtworkResolver.stripSeason(sourceTitle);
                if (!TextUtils.equals(stripped, sourceTitle)) item = cache.findManual(siteKey, vodId, stripped, language);
            }
            return item != null && item.getTmdbId() > 0 ? item : null;
        } catch (Throwable e) {
            return null;
        }
    }

    private static List<String> aliases(String sourceTitle) {
        if (TextUtils.isEmpty(sourceTitle)) return Collections.singletonList("");
        List<String> list = new ArrayList<>();
        list.add(sourceTitle);
        String stripped = HeroArtworkResolver.stripSeason(sourceTitle);
        if (!TextUtils.isEmpty(stripped) && !stripped.equals(sourceTitle)) list.add(stripped);
        return list;
    }

    private static String memKey(String siteKey, String vodId, String sourceTitle) {
        return siteKey + AppDatabase.SYMBOL + vodId + AppDatabase.SYMBOL + nullToEmpty(sourceTitle);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
