package com.fongmi.android.tv.utils;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import com.fongmi.android.tv.bean.TmdbConfig;
import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.service.PersonalRecommendationService;
import com.fongmi.android.tv.service.TmdbService;
import com.fongmi.android.tv.setting.Setting;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 首页 V2 hero 的信息链路：片名 → TMDB search → detail(images) 一次性取出
 * 背景图、剧名 logo、上映日期、类型、评分、简介，另外补一次豆瓣评分。
 *
 * <p>结果按片名进程内缓存，失败的也缓存空对象，避免焦点在长列表上滑动时反复打 TMDB。
 */
public final class HeroArtworkResolver {

    public interface Callback {
        void onInfo(HeroInfo info);
    }

    /** hero 需要展示的全部字段，字段为空表示 TMDB 没给。 */
    public static final class HeroInfo {

        public static final HeroInfo EMPTY = new HeroInfo("", "", "", "", "", "", "", 0, 0, "", 0, "");

        public final String backdrop;
        public final String logo;
        public final String poster;
        public final String overview;
        public final String date;
        public final String genre;
        public final String mediaType;
        public final double vote;
        public final double douban;
        public final String doubanTitle;
        public final int episodes;
        /** 首页首行第二段：TMDB 的「更新至N集 / 全N集」，电影或 TMDB 没给时为空。 */
        public final String episodesText;

        public HeroInfo(String backdrop, String logo, String poster, String overview, String date, String genre, String mediaType, double vote, double douban, String doubanTitle, int episodes, String episodesText) {
            this.backdrop = backdrop;
            this.logo = logo;
            this.poster = poster;
            this.overview = overview;
            this.date = date;
            this.genre = genre;
            this.mediaType = mediaType;
            this.vote = vote;
            this.douban = douban;
            this.doubanTitle = doubanTitle;
            this.episodes = episodes;
            this.episodesText = episodesText == null ? "" : episodesText;
        }

        public HeroInfo withDouban(double douban, String doubanTitle) {
            return new HeroInfo(backdrop, logo, poster, overview, date, genre, mediaType, vote, douban, doubanTitle, episodes, episodesText);
        }
    }

    private static final int CACHE_SIZE = 80;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "hero-artwork");
        thread.setDaemon(true);
        return thread;
    });
    private static final ExecutorService DOUBAN_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "hero-douban");
        thread.setDaemon(true);
        return thread;
    });

    private final TmdbService service = new TmdbService();
    private final PersonalRecommendationService doubanService = new PersonalRecommendationService();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, HeroInfo> cache = new LinkedHashMap<>(CACHE_SIZE, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, HeroInfo> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    /** 去掉片名尾部的"第X季 / 第X部 / Season N / S01"：只用剧名本体去搜 TMDB 海报。 */
    private static final java.util.regex.Pattern SEASON_TAIL = java.util.regex.Pattern.compile(
            "\\s*\\(?\\s*(第\\s*[0-9一二三四五六七八九十百零两]+\\s*季|第\\s*[0-9一二三四五六七八九十百零两]+\\s*部|season\\s*\\d+|s\\d{1,2})\\s*\\)?\\s*$",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    public static String stripSeason(String name) {
        if (TextUtils.isEmpty(name)) return "";
        String out = SEASON_TAIL.matcher(name.trim()).replaceAll("");
        out = out.replaceAll("\\s+", " ").trim();
        return TextUtils.isEmpty(out) ? name.trim() : out;
    }

    public void resolve(String name, int year, Callback callback) {
        String key = stripSeason(name);
        if (TextUtils.isEmpty(key)) {
            callback.onInfo(HeroInfo.EMPTY);
            return;
        }
        HeroInfo hit;
        synchronized (cache) {
            hit = cache.get(key);
        }
        if (hit != null) {
            callback.onInfo(hit);
            return;
        }
        EXECUTOR.execute(() -> {
            HeroInfo base = load(key, year);
            synchronized (cache) {
                cache.put(key, base);
            }
            main.post(() -> callback.onInfo(base));
            if (base == HeroInfo.EMPTY) return;
            DOUBAN_EXECUTOR.execute(() -> {
                double douban = fetchDouban(base.doubanTitle.isEmpty() ? key : base.doubanTitle, base.mediaType, year);
                if (douban <= 0) return;
                HeroInfo merged = base.withDouban(douban, base.doubanTitle);
                synchronized (cache) {
                    cache.put(key, merged);
                }
                main.post(() -> callback.onInfo(merged));
            });
        });
    }

    private double fetchDouban(String title, String mediaType, int year) {
        try {
            PersonalRecommendationService.DoubanRating rating = doubanService.loadDoubanRating(title, mediaType, year);
            return rating == null || rating.isEmpty() ? 0 : rating.getRating();
        } catch (Throwable e) {
            return 0;
        }
    }

    private HeroInfo load(String keyword, int year) {
        try {
            TmdbConfig config = TmdbConfig.objectFrom(Setting.getTmdbConfig());
            if (config == null || !config.isReady()) return HeroInfo.EMPTY;
            List<TmdbItem> items = service.search(keyword, config);
            if (items.isEmpty()) return HeroInfo.EMPTY;
            TmdbItem item = items.get(0);
            try {
                return fromDetail(item, service.detail(item, config, false), config);
            } catch (Throwable e) {
                // detail 炸了也别丢整条：至少把 search 结果里的竖版海报留给右上小卡片
                return fromItem(item);
            }
        } catch (Throwable e) {
            return HeroInfo.EMPTY;
        }
    }

    /** 用户在首页手动匹配（方向下键 → TMDB 弹窗）选定后，直接用这条 item 重取 hero 图与简介。 */
    public void resolve(TmdbItem item, String cacheKey, Callback callback) {
        if (item == null) {
            callback.onInfo(HeroInfo.EMPTY);
            return;
        }
        String key = manualKey(item, cacheKey);
        HeroInfo hit;
        synchronized (cache) {
            hit = cache.get(key);
        }
        if (hit != null) {
            callback.onInfo(hit);
            return;
        }
        EXECUTOR.execute(() -> {
            HeroInfo info = load(item);
            synchronized (cache) {
                cache.put(key, info);
            }
            main.post(() -> callback.onInfo(info));
        });
    }

    /**
     * 手动匹配的缓存 key 必须带上 tmdb id：同一个剧名之前按名字自动猜过 TMDB（缓存里可能
     * 是错配或无剧照的空结果），拿剧名当 key 会直接命中旧值，选中候选后 hero 只闪一下不变图。
     */
    private static String manualKey(TmdbItem item, String cacheKey) {
        String base = stripSeason(TextUtils.isEmpty(cacheKey) ? item.getTitle() : cacheKey);
        return base + "#tmdb:" + item.getMediaType() + ":" + item.getTmdbId();
    }

    private HeroInfo load(TmdbItem item) {
        try {
            TmdbConfig config = TmdbConfig.objectFrom(Setting.getTmdbConfig());
            if (config == null || !config.isReady()) return HeroInfo.EMPTY;
            return fromDetail(item, service.detail(item, config, false), config);
        } catch (Throwable e) {
            return HeroInfo.EMPTY;
        }
    }

    /** 只拿到 search 结果（detail 没取到）时的兜底：竖版海报给右上小卡片，其余留给站点数据。 */
    private HeroInfo fromItem(TmdbItem item) {
        String poster = item == null || item.getPosterUrl() == null ? "" : item.getPosterUrl();
        String mediaType = item == null ? "" : item.getMediaType();
        return new HeroInfo("", "", poster, "", "", "", mediaType, 0, 0, "", 0, "");
    }

    private HeroInfo fromDetail(TmdbItem item, JsonObject detail, TmdbConfig config) {
        String backdrop = TmdbImageSelector.tierUrl(TmdbImageSelector.heroBackdrop(detail, config.getImageBase(), config.getBackdropBase()), "w1920");
        // detail 里没有横版图（有些片子只有竖版）时，用候选卡自带的 backdrop 兜底，
        // 免得手动匹配后 hero 退化成壁纸、只"闪一下"
        if (isEmpty(backdrop)) backdrop = TmdbImageSelector.tierUrl(item.getBackdropUrl(), "w1920");
        String logo = TmdbImageSelector.logo(detail, config.getImageBase());
        if (isEmpty(logo)) logo = logoFromImages(item, config);
        // 首页列表里的 pic 有时是空字符串（站点只给名字/id），右侧竖版小卡片就靠这张 TMDB 海报
        String poster = TmdbImageSelector.tierUrl(TmdbImageSelector.poster(detail, config.getImageBase(), ""), "w342");
        if (isEmpty(poster)) poster = TmdbImageSelector.posterTier(item.getPosterUrl());
        String overview = string(detail, "overview");
        String date = string(detail, "release_date", "first_air_date", "air_date");
        String genre = firstGenre(detail);
        String mediaType = item.getMediaType();
        double vote = number(detail, "vote_average");
        int episodes = integer(detail, "number_of_episodes");
        return new HeroInfo(isEmpty(backdrop) ? "" : backdrop, logo, poster, overview, date, genre, mediaType, vote, 0, "", episodes, episodesText(mediaType, detail, episodes));
    }

    /**
     * 照 261124 的 vg3.h：剧集用 TMDB 的 number_of_episodes + status 生成首页首行的集数文案。
     *
     * <p>status=Ended → 「全N集」；连载中 → 「更新至 latest(last_episode_to_air 的集号)N集」；
     * 电影没有集数，返回空串（这一段就不显示，也不拿站点的「评分：x.x」来凑）。
     */
    private String episodesText(String mediaType, JsonObject detail, int episodes) {
        if (!"tv".equalsIgnoreCase(mediaType)) return "";
        if ("Ended".equals(string(detail, "status"))) return episodes > 0 ? "全" + episodes + "集" : "";
        JsonElement last = detail.has("last_episode_to_air") ? detail.get("last_episode_to_air") : null;
        if (last != null && last.isJsonObject()) {
            int number = integer(last.getAsJsonObject(), "episode_number");
            if (number > 0) return "更新至" + number + "集";
        }
        return episodes > 0 ? "更新至" + episodes + "集" : "";
    }

    /**
     * 照 261124 补一发独立图片列表：详情 {@code append_to_response=images} 会按请求语言过滤，
     * 非中英片（只有 {@code iso_639_1=id/ko/ja} 的 logo）在 append 结果里是空的，拿不到剧名 logo。
     * 这一发只在详情 logos 真的空的时候才打，而且 {@code /{type}/{id}/images} 不过滤语言。
     */
    private String logoFromImages(TmdbItem item, TmdbConfig config) {
        try {
            JsonObject images = service.images(item, config);
            if (images == null) return "";
            // 独立端点的响应是 {id, backdrops, logos, posters}，把它包成 logo() 认识的 images 节点
            JsonObject wrapped = new JsonObject();
            wrapped.add("images", images);
            return TmdbImageSelector.logo(wrapped, config.getImageBase());
        } catch (Throwable e) {
            return "";
        }
    }

    private String firstGenre(JsonObject detail) {
        JsonArray genres = detail.has("genres") && detail.get("genres").isJsonArray() ? detail.getAsJsonArray("genres") : null;
        if (genres == null || genres.isEmpty()) return "";
        JsonElement element = genres.get(0);
        if (!element.isJsonObject()) return "";
        return string(element.getAsJsonObject(), "name");
    }

    private String string(JsonObject object, String... keys) {
        if (object == null) return "";
        for (String key : keys) {
            try {
                if (object.has(key) && !object.get(key).isJsonNull()) {
                    String value = object.get(key).getAsString();
                    if (!TextUtils.isEmpty(value)) return value;
                }
            } catch (Throwable ignored) {
            }
        }
        return "";
    }

    private int integer(JsonObject object, String key) {
        try {
            if (object == null || !object.has(key) || object.get(key).isJsonNull()) return 0;
            return object.get(key).getAsInt();
        } catch (Throwable e) {
            return 0;
        }
    }

    private double number(JsonObject object, String key) {
        try {
            if (object == null || !object.has(key) || object.get(key).isJsonNull()) return 0;
            return object.get(key).getAsDouble();
        } catch (Throwable e) {
            return 0;
        }
    }

    private boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }
}


