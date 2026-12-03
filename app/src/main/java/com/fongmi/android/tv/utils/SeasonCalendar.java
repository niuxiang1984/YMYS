package com.fongmi.android.tv.utils;

import android.content.Context;
import android.text.TextUtils;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.bean.TmdbConfig;
import com.fongmi.android.tv.bean.TmdbEpisode;
import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.service.TmdbService;
import com.fongmi.android.tv.setting.Setting;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 追剧日历：每部收藏剧「哪一天更新到第几集」，以及这部剧是否已经完结。
 *
 * <p>数据形如 {@code {"2026-12-02": {"风生水起": "S01E15 E16"}}}，由 TMDB 的季表
 * （{@code /tv/{id}/season/{n}}）按 {@code air_date + episode_number} 聚合而来，
 * 落地在 SharedPreferences，供收藏页顶部日历做「某天有更新的剧」筛选与 hero meta 里的
 * {@code 12-02 S01E15}，同时把「完结剧 / 追更」两个入口撑起来。
 */
public final class SeasonCalendar {

    private static final String SP = "keep_calendar";
    private static final String KEY_DATA = "data";
    private static final String KEY_SHOWS = "shows";
    private static final long REFRESH_INTERVAL = 10 * 60 * 1000L;
    private static final int DAYS_BACK = 1;
    private static final int DAYS_AHEAD = 14;

    private static final Pattern SEASON_NO = Pattern.compile(
            "第\\s*([0-9一二三四五六七八九十]+)\\s*[季部]|season\\s*(\\d+)|(?i)\\bs(\\d{1,2})\\b");

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);

    /** date -> name -> "S01E15 E16" */
    private static Map<String, Map<String, String>> sData;
    /** name -> Show */
    private static Map<String, Show> sShows;
    private static long sLastRefresh;

    private SeasonCalendar() {
    }

    /** 某天有更新的剧名；没有任何数据时返回空集合。 */
    public static Set<String> get(String date) {
        Map<String, String> map = loadData().get(date);
        return map == null ? Collections.emptySet() : map.keySet();
    }

    /** hero meta 尾巴：{@code 12-02 S01E15}。 */
    public static String episodesText(String tab, String name) {
        if (TextUtils.isEmpty(tab) || TextUtils.isEmpty(name)) return "";
        if (!tab.matches("\\d{4}-\\d{2}-\\d{2}")) return "";
        Map<String, String> map = loadData().get(tab);
        if (map == null) return "";
        String episodes = map.get(name);
        if (TextUtils.isEmpty(episodes)) return "";
        return tab.substring(5) + " " + episodes;
    }

    /** 已经完结（TMDB status=Ended）；不知道的返回 false。 */
    public static boolean isEnded(String name) {
        Show show = loadShows().get(name);
        return show != null && show.ended;
    }

    /** 还在更新（TMDB 上是 tv 且未完结）；完全没匹配到 TMDB 的按「在更」兜底。 */
    public static boolean isSeries(String name) {
        Show show = loadShows().get(name);
        if (show == null) return true;
        return show.tv && !show.ended;
    }

    /** 电影（TMDB 上是 movie）；收藏页日历的「电影」节点就靠它撑起来。 */
    public static boolean isMovie(String name) {
        Show show = loadShows().get(name);
        return show != null && !show.tv;
    }

    /** 有日历数据的剧（至少有一天排期）。 */
    public static boolean hasCalendar(String name) {
        Show show = loadShows().get(name);
        return show != null && !show.episodes.isEmpty();
    }

    /** 后台补日历数据：对每部剧取 TMDB 当季播出表，把播出日与集号记进来。 */
    public static void refresh(List<Keep> keeps) {
        refresh(keeps, null);
    }

    public static void refresh(List<Keep> keeps, Runnable done) {
        if (keeps == null || keeps.isEmpty()) {
            if (done != null) App.post(done);
            return;
        }
        loadData();
        loadShows();
        if (System.currentTimeMillis() - sLastRefresh < REFRESH_INTERVAL) {
            if (done != null) App.post(done);
            return;
        }
        if (!RUNNING.compareAndSet(false, true)) {
            if (done != null) App.post(done);
            return;
        }
        List<String> names = new ArrayList<>();
        for (Keep keep : keeps) {
            if (keep == null || TextUtils.isEmpty(keep.getVodName())) continue;
            if (!names.contains(keep.getVodName())) names.add(keep.getVodName());
        }
        final Runnable finish = done == null ? null : () -> App.post(done);
        EXECUTOR.execute(() -> {
            try {
                Map<String, Map<String, String>> data = new LinkedHashMap<>();
                Map<String, Show> shows = new LinkedHashMap<>(loadShows());
                TmdbConfig config = TmdbConfig.objectFrom(Setting.getTmdbConfig());
                if (config != null && config.isReady()) {
                    TmdbService service = new TmdbService();
                    for (String name : names) {
                        Show show = load(service, config, name);
                        if (show == null) continue;
                        shows.put(name, show);
                        for (Map.Entry<String, String> entry : show.episodes.entrySet()) {
                            data.computeIfAbsent(entry.getKey(), k -> new LinkedHashMap<>())
                                    .put(name, entry.getValue());
                        }
                    }
                    sLastRefresh = System.currentTimeMillis();
                    save(data, shows);
                }
            } catch (Throwable ignored) {
            } finally {
                RUNNING.set(false);
                if (finish != null) finish.run();
            }
        });
    }

    /** 单部剧：搜 TMDB → 取详情（类型/完结状态）→ 取当季集表 → 聚合成 日期→集号文本。 */
    private static Show load(TmdbService service, TmdbConfig config, String name) {
        try {
            String keyword = HeroArtworkResolver.stripSeason(name);
            if (TextUtils.isEmpty(keyword)) return null;
            List<TmdbItem> items = service.search(keyword, config);
            if (items == null || items.isEmpty()) return null;
            TmdbItem item = items.get(0);
            Show show = new Show();
            show.tv = "tv".equalsIgnoreCase(item.getMediaType());
            if (!show.tv) {
                // 电影没有「在更」的概念，直接归到完结剧
                show.ended = true;
                return show;
            }
            JsonObject detail = null;
            try {
                detail = service.detail(item, config, false);
            } catch (Throwable ignored) {
            }
            if (detail != null) {
                String status = string(detail, "status");
                if (!TextUtils.isEmpty(status)) {
                    show.ended = "Ended".equalsIgnoreCase(status) || "Canceled".equalsIgnoreCase(status);
                } else {
                    show.ended = stale(detail, 30);
                }
            }
            int season = seasonNo(name);
            JsonObject seasonJson = service.season(item, season, config);
            List<TmdbEpisode> episodes = service.episodes(seasonJson, config);
            if (episodes == null) return show;
            Map<String, StringBuilder> grouped = new LinkedHashMap<>();
            for (TmdbEpisode episode : episodes) {
                String date = episode.getDate();
                int number = episode.getNumber();
                if (TextUtils.isEmpty(date) || number <= 0) continue;
                if (!inWindow(date)) continue;
                StringBuilder builder = grouped.computeIfAbsent(date, k -> new StringBuilder());
                if (builder.length() == 0) {
                    builder.append(String.format(Locale.US, "S%02dE%02d", season, number));
                } else {
                    builder.append(String.format(Locale.US, "-E%02d", number));
                }
            }
            for (Map.Entry<String, StringBuilder> entry : grouped.entrySet()) {
                show.episodes.put(entry.getKey(), entry.getValue().toString());
            }
            return show;
        } catch (Throwable e) {
            return null;
        }
    }

    /** status 缺失时的兜底：最后一集已经播完超过 N 天，就当作完结。 */
    private static boolean stale(JsonObject detail, int days) {
        try {
            if (!detail.has("last_episode_to_air") || detail.get("last_episode_to_air").isJsonNull()) return false;
            String air = string(detail.getAsJsonObject("last_episode_to_air"), "air_date");
            if (TextUtils.isEmpty(air)) return false;
            long time = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(air).getTime();
            return System.currentTimeMillis() - time > days * 24L * 3600 * 1000;
        } catch (Throwable e) {
            return false;
        }
    }

    private static boolean inWindow(String date) {        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        try {
            Calendar today = Calendar.getInstance();
            dayStart(today, -DAYS_BACK);
            Calendar end = Calendar.getInstance();
            dayStart(end, DAYS_AHEAD);
            long time = format.parse(date).getTime();
            return time >= today.getTimeInMillis() && time <= end.getTimeInMillis();
        } catch (Throwable e) {
            return false;
        }
    }

    private static void dayStart(Calendar calendar, int offset) {
        calendar.add(Calendar.DAY_OF_MONTH, offset);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
    }

    /** 「第2季 / Season 2 / S02」里的季号，取不到按 1。 */
    private static int seasonNo(String name) {
        Matcher matcher = SEASON_NO.matcher(name == null ? "" : name);
        if (!matcher.find()) return 1;
        String value = matcher.group(1) != null ? matcher.group(1) : matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
        try {
            if (value != null && value.matches("\\d+")) return Math.max(1, Integer.parseInt(value));
            if (value != null && value.length() == 1) return Math.max(1, "零一二三四五六七八九十".indexOf(value));
        } catch (Throwable ignored) {
        }
        return 1;
    }

    private static String string(JsonObject json, String key) {
        try {
            if (json != null && json.has(key) && !json.get(key).isJsonNull()) return json.get(key).getAsString();
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static synchronized Map<String, Map<String, String>> loadData() {
        if (sData != null) return sData;
        sData = new LinkedHashMap<>();
        try {
            String json = App.get().getSharedPreferences(SP, Context.MODE_PRIVATE).getString(KEY_DATA, "");
            if (!TextUtils.isEmpty(json)) {
                Type type = new TypeToken<Map<String, Map<String, String>>>() {
                }.getType();
                Map<String, Map<String, String>> data = App.gson().fromJson(json, type);
                if (data != null) sData.putAll(data);
            }
        } catch (Throwable ignored) {
        }
        return sData;
    }

    private static synchronized Map<String, Show> loadShows() {
        if (sShows != null) return sShows;
        sShows = new LinkedHashMap<>();
        try {
            String json = App.get().getSharedPreferences(SP, Context.MODE_PRIVATE).getString(KEY_SHOWS, "");
            if (!TextUtils.isEmpty(json)) {
                Type type = new TypeToken<Map<String, Show>>() {
                }.getType();
                Map<String, Show> shows = App.gson().fromJson(json, type);
                if (shows != null) sShows.putAll(shows);
            }
        } catch (Throwable ignored) {
        }
        return sShows;
    }

    private static synchronized void save(Map<String, Map<String, String>> data, Map<String, Show> shows) {
        sData = data == null ? new LinkedHashMap<>() : new LinkedHashMap<>(data);
        sShows = shows == null ? new LinkedHashMap<>() : new LinkedHashMap<>(shows);
        try {
            App.get().getSharedPreferences(SP, Context.MODE_PRIVATE).edit()
                    .putString(KEY_DATA, App.gson().toJson(sData))
                    .putString(KEY_SHOWS, App.gson().toJson(sShows))
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    /** 单部剧的 TMDB 形态：是否剧集、是否完结、以及排期表。 */
    static final class Show {

        boolean tv;
        boolean ended;
        Map<String, String> episodes = new LinkedHashMap<>();
    }
}
