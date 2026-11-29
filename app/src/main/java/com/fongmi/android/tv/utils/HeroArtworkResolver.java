package com.fongmi.android.tv.utils;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import com.fongmi.android.tv.bean.TmdbConfig;
import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.service.TmdbService;
import com.fongmi.android.tv.setting.Setting;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 首页 V2 hero 取图链路：片名 → TMDB search → detail(images) → 横版海报。
 *
 * <p>国产剧的 backdrop 基本都带文字标记，所以这里不做无字筛选，直接取分辨率/投票最优的横版图
 * （见 {@link TmdbImageSelector#heroBackdrop}）。结果按片名进程内缓存，失败的也缓存空串，
 * 避免焦点在长列表上滑动时反复打 TMDB；TMDB 侧还有文件缓存兜底。
 */
public final class HeroArtworkResolver {

    public interface Callback {
        void onArtwork(String url);
    }

    private static final int CACHE_SIZE = 80;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "hero-artwork");
        thread.setDaemon(true);
        return thread;
    });

    private final TmdbService service = new TmdbService();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, String> cache = new LinkedHashMap<>(CACHE_SIZE, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    public void resolve(String name, Callback callback) {
        String key = name == null ? "" : name.trim();
        if (TextUtils.isEmpty(key)) {
            callback.onArtwork("");
            return;
        }
        String hit;
        synchronized (cache) {
            hit = cache.get(key);
        }
        if (hit != null) {
            callback.onArtwork(hit);
            return;
        }
        EXECUTOR.execute(() -> {
            String url = load(key);
            synchronized (cache) {
                cache.put(key, url);
            }
            main.post(() -> callback.onArtwork(url));
        });
    }

    private String load(String keyword) {
        try {
            TmdbConfig config = TmdbConfig.objectFrom(Setting.getTmdbConfig());
            if (config == null || !config.isReady()) return "";
            List<TmdbItem> items = service.search(keyword, config);
            if (items.isEmpty()) return "";
            JsonObject detail = service.detail(items.get(0), config, false);
            String url = TmdbImageSelector.heroBackdrop(detail, config.getImageBase(), config.getBackdropBase());
            return TmdbImageSelector.tierUrl(url, "w1280");
        } catch (Throwable e) {
            return "";
        }
    }
}
