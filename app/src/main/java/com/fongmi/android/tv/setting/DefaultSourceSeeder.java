package com.fongmi.android.tv.setting;

import android.text.TextUtils;

import com.fongmi.android.tv.bean.TmdbConfig;
import com.github.catvod.utils.Prefers;

/**
 * 首次启动内置测试源与 TMDB Key（用户已同意测试包内置）。
 */
public final class DefaultSourceSeeder {

    private static final String KEY_SEEDED = "default_source_seeded";
    private static final String DEFAULT_VOD = "http://ym.yimiios.vip/tv";
    /** 当前有效的内置 Key（2026-11-29 实测 search/detail/images/still 全 200）。 */
    private static final String TMDB_KEY = "d7040155454e7fdf547c4d889ebbcca7";
    /** 已失效的内置 Key（TMDB 返回 status_code 7 Invalid API key），装在设备上的老配置要替换掉。 */
    private static final String TMDB_KEY_REVOKED = "d7040155454e7fdf547c4d889ebccca7";
    private static final String DEFAULT_TMDB_JSON = "{\"apiBase\":\"https://api.tmdb.org/3\",\"apiKey\":\"" + TMDB_KEY + "\",\"apiKeyCompat\":\"" + TMDB_KEY + "\"}";

    private DefaultSourceSeeder() {
    }

    public static void seed() {
        try {
            migrateRevokedKey();
            if (Prefers.getBoolean(KEY_SEEDED, false)) return;
            if (TextUtils.isEmpty(Prefers.getString("config_0"))) Prefers.put("config_0", DEFAULT_VOD);
            if (!TmdbConfig.objectFrom(Setting.getTmdbConfig()).isReady()) Setting.putTmdbConfig(DEFAULT_TMDB_JSON);
            Prefers.put(KEY_SEEDED, true);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 老设备里已经 seed 过的配置仍指向被吊销的 Key，启动时静默换新，避免首页 hero 拉不到图。
     */
    private static void migrateRevokedKey() {
        TmdbConfig config = TmdbConfig.objectFrom(Setting.getTmdbConfig());
        if (config == null) return;
        String key = config.getApiKey();
        if (key == null) return;
        if (!TMDB_KEY_REVOKED.equalsIgnoreCase(key.trim())) return;
        Setting.putTmdbConfig(DEFAULT_TMDB_JSON);
    }
}
