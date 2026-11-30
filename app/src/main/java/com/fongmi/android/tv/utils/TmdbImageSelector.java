package com.fongmi.android.tv.utils;

import com.fongmi.android.tv.bean.TmdbItem;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class TmdbImageSelector {

    private enum Orientation {
        LANDSCAPE,
        PORTRAIT,
        UNKNOWN
    }

    public static List<String> backgrounds(JsonObject detail, String imageBase, String backdropBase, boolean preferLandscape, int limit) {
        List<String> preferred = preferLandscape
                ? backdrops(detail, backdropBase, limit)
                : posters(detail, imageBase, limit);
        if (!preferred.isEmpty()) return preferred;
        return preferLandscape
                ? posters(detail, imageBase, limit)
                : backdrops(detail, backdropBase, limit);
    }


    public static List<String> backdrops(JsonObject detail, String backdropBase, int limit) {
        List<Candidate> candidates = new ArrayList<>();
        addImages(candidates, detail, "backdrops", backdropBase, Orientation.LANDSCAPE);
        addRootImage(candidates, detail, "backdrop_path", backdropBase, Orientation.LANDSCAPE);
        return urls(candidates, limit);
    }

    /**
     * 首页 V2 hero 背景，照 261124 的两层顺序（{@code vg3#p()} + {@code vg3#r()}）：
     * <ol>
     *   <li>详情主字段 {@code backdrop_path}；</li>
     *   <li>为空时取 {@code images.backdrops} 里按返回顺序第一张有 {@code file_path} 的。</li>
     * </ol>
     * 不比像素/投票、不拿竖版海报凑、也不退剧照：261124 这两层都没有图时就干脆留空，
     * 首页 hero 直接透出壁纸（这也是本工程既定行为）。尺寸由调用方统一提到 {@code w1920}。
     */
    public static String heroBackdrop(JsonObject detail, String imageBase, String backdropBase) {
        String main = image(backdropBase, string(detail, "backdrop_path"));
        if (!isEmpty(main)) return main;
        for (JsonElement element : array(detail, "images", "backdrops")) {
            if (!element.isJsonObject()) continue;
            String path = string(element.getAsJsonObject(), "file_path");
            if (isEmpty(path)) continue;
            String url = image(backdropBase, path);
            if (!isEmpty(url)) return url;
        }
        return "";
    }

    private static String best(JsonObject detail, String base, String key, Orientation orientation) {
        List<Candidate> candidates = new ArrayList<>();
        for (JsonElement element : array(detail, "images", key)) {
            if (!element.isJsonObject()) continue;
            JsonObject object = element.getAsJsonObject();
            String url = image(base, string(object, "file_path"));
            if (isEmpty(url)) continue;
            int width = integer(object, "width");
            int height = integer(object, "height");
            if (orientation(width, height, Orientation.UNKNOWN) != orientation) continue;
            candidates.add(new Candidate(url, orientation, pixels(width, height), number(object, "vote_average"), integer(object, "vote_count"), 0));
        }
        List<String> urls = urls(candidates, 1);
        return urls.isEmpty() ? "" : urls.get(0);
    }

    public static List<String> posters(JsonObject detail, String imageBase, int limit) {
        List<Candidate> candidates = new ArrayList<>();
        addImages(candidates, detail, "posters", imageBase, Orientation.PORTRAIT);
        addRootImage(candidates, detail, "poster_path", imageBase, Orientation.PORTRAIT);
        return urls(candidates, limit);
    }

    private static List<String> urls(List<Candidate> candidates, int limit) {
        candidates.sort(Comparator
                .comparingInt((Candidate item) -> item.sourceRank)
                .thenComparing(Comparator.comparingLong((Candidate item) -> item.pixels).reversed())
                .thenComparing(Comparator.comparingDouble((Candidate item) -> item.voteAverage).reversed())
                .thenComparing(Comparator.comparingInt((Candidate item) -> item.voteCount).reversed()));
        List<String> urls = new ArrayList<>();
        int max = limit <= 0 ? Integer.MAX_VALUE : limit;
        for (Candidate candidate : candidates) {
            if (urls.contains(candidate.url)) continue;
            urls.add(candidate.url);
            if (urls.size() >= max) break;
        }
        return urls;
    }


    public static String poster(JsonObject detail, String imageBase, String fallback) {
        List<Candidate> candidates = new ArrayList<>();
        addImages(candidates, detail, "posters", imageBase, Orientation.PORTRAIT);
        addRootImage(candidates, detail, "poster_path", imageBase, Orientation.PORTRAIT);
        candidates.sort(Comparator
                .comparingInt((Candidate item) -> item.sourceRank)
                .thenComparing(Comparator.comparingLong((Candidate item) -> item.pixels).reversed())
                .thenComparing(Comparator.comparingDouble((Candidate item) -> item.voteAverage).reversed())
                .thenComparing(Comparator.comparingInt((Candidate item) -> item.voteCount).reversed()));
        for (Candidate candidate : candidates) {
            if (!isEmpty(candidate.url)) return candidate.url;
        }
        return originalUrl(fallback);
    }

    /**
     * 首页 V2 的剧名 logo：取 images.logos 里的位图（svg 不行），中文优先、英文次之、
     * 无语言图再次之，最后兜任意语言。
     *
     * <p>最后一档是针对非中英片：印尼/泰/韩/日这类站点剧集在 TMDB 上往往只有
     * {@code iso_639_1 = id/ko/ja} 的 logo，只认 zh/en 就只剩文字剧名，而 261124 原件是能显示出来的。
     */
    public static String logo(JsonObject detail, String imageBase) {
        String zh = pickLogo(detail, imageBase, "zh");
        if (!isEmpty(zh)) return zh;
        String en = pickLogo(detail, imageBase, "en");
        if (!isEmpty(en)) return en;
        String none = pickLogo(detail, imageBase, null);
        if (!isEmpty(none)) return none;
        return pickLogo(detail, imageBase, ANY_LANG);
    }

    private static final String ANY_LANG = "*";

    private static String pickLogo(JsonObject detail, String base, String lang) {
        boolean any = ANY_LANG.equals(lang);
        for (JsonElement element : array(detail, "images", "logos")) {
            if (!element.isJsonObject()) continue;
            JsonObject object = element.getAsJsonObject();
            String path = string(object, "file_path");
            if (isEmpty(path) || path.toLowerCase().endsWith(".svg")) continue;
            String iso = string(object, "iso_639_1");
            if (!any) {
                if (lang == null ? !isEmpty(iso) : iso == null || !iso.toLowerCase().startsWith(lang)) continue;
            }
            // 照 261124（vg3#t(JsonObject)）：按 TMDB 返回顺序取第一个语言命中的位图，不比像素大小。
            // 同一部剧常有「竖版书法」和「横排大字」两张 zh logo，261124 拿到的是返回顺序里靠前的竖版，
            // 我们按像素最大挑就挑到了横排那张，所以 logo 又宽又不像。
            String url = tierUrl(image(base, path), "w500");
            if (isEmpty(url)) continue;
            return url;
        }
        return "";
    }

    public static String cardImage(TmdbItem item, boolean landscape) {
        if (item == null) return "";
        return landscape ? item.getBackdropUrl() : item.getPosterUrl();
    }

    public static String originalUrl(String url) {
        if (isEmpty(url)) return "";
        int marker = url.indexOf("/t/p/");
        if (marker >= 0) {
            int sizeStart = marker + "/t/p/".length();
            int sizeEnd = url.indexOf('/', sizeStart);
            if (sizeEnd > sizeStart) return url.substring(0, sizeStart) + "original" + url.substring(sizeEnd);
        }
        return url.replaceFirst("/(w\\d+|h\\d+|original)/", "/original/");
    }

    /**
     * 把 TMDB 图片地址换成官方档位（如 {@code w500}）；非 TMDB {@code /t/p/} 路径原样返回。
     * <p>
     * 只使用官方 OAS 声明过的档位：poster {@code w92/w154/w185/w342/w500/w780/original}、
     * backdrop {@code w300/w780/w1280/original}、still {@code w92/w185/w300/original}。
     * 代理包装线路（wsrv/itv666）把原始地址放在 query 里，包含 {@code /t/p/} 时同样可替换；
     * 编码过或无法识别时返回原地址，宁可不优化也不破图。
     */
    public static String tierUrl(String url, String size) {
        if (isEmpty(url) || isEmpty(size)) return isEmpty(url) ? "" : url;
        int marker = url.indexOf("/t/p/");
        if (marker < 0) return url;
        int sizeStart = marker + "/t/p/".length();
        int sizeEnd = url.indexOf('/', sizeStart);
        if (sizeEnd <= sizeStart) return url;
        return url.substring(0, sizeStart) + size.trim() + url.substring(sizeEnd);
    }

    /** 详情页 rail 的海报缩略图档位（实测原图 1,187,694B → w500 85,680B）。 */
    public static String posterTier(String url) {
        return tierUrl(url, "w500");
    }

    /** 详情页 rail 的图集/剧照缩略图档位（backdrop 官方档位 w780）。 */
    public static String photoTier(String url) {
        return tierUrl(url, "w780");
    }

    /**
     * 详情页 hero 海报档位（poster 官方档位 {@code w780}）。
     * <p>
     * hero 海报显示尺寸远小于原图，实测 original 1,187,694B / w780 201,063B（−83%），
     * 解码后按显示尺寸缩放，画质无可见差异。
     */
    public static String heroPosterTier(String url) {
        return tierUrl(url, "w780");
    }

    private static void addImages(List<Candidate> candidates, JsonObject detail, String key, String base, Orientation fallback) {
        JsonArray images = array(detail, "images", key);
        for (JsonElement element : images) {
            if (!element.isJsonObject()) continue;
            JsonObject object = element.getAsJsonObject();
            String path = string(object, "file_path");
            String url = image(base, path);
            if (isEmpty(url)) continue;
            int width = integer(object, "width");
            int height = integer(object, "height");
            candidates.add(new Candidate(url, orientation(width, height, fallback), pixels(width, height), number(object, "vote_average"), integer(object, "vote_count"), 0));
        }
    }

    private static void addRootImage(List<Candidate> candidates, JsonObject detail, String key, String base, Orientation orientation) {
        String url = image(base, string(detail, key));
        if (!isEmpty(url)) candidates.add(new Candidate(url, orientation, 0, 0, 0, 1));
    }

    private static List<Candidate> filter(List<Candidate> candidates, Orientation orientation) {
        List<Candidate> result = new ArrayList<>();
        for (Candidate candidate : candidates) if (candidate.orientation == orientation) result.add(candidate);
        return result;
    }

    private static String image(String base, String path) {
        if (isEmpty(path)) return "";
        String normalizedBase = originalBase(base);
        return TmdbProxy.imageUrl(normalizedBase, path);
    }

    private static String originalBase(String base) {
        if (isEmpty(base)) return "";
        String value = base.trim();
        if (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        int marker = value.indexOf("/t/p/");
        if (marker >= 0) return value.substring(0, marker + "/t/p/".length()) + "original";
        return value;
    }

    private static Orientation orientation(int width, int height, Orientation fallback) {
        if (width > 0 && height > 0) return width >= height ? Orientation.LANDSCAPE : Orientation.PORTRAIT;
        return fallback == null ? Orientation.UNKNOWN : fallback;
    }

    private static long pixels(int width, int height) {
        return Math.max(0, width) * (long) Math.max(0, height);
    }

    private static JsonArray array(JsonObject object, String... keys) {
        JsonElement current = object;
        for (String key : keys) {
            if (current == null || !current.isJsonObject()) return new JsonArray();
            JsonObject currentObject = current.getAsJsonObject();
            if (!currentObject.has(key) || currentObject.get(key).isJsonNull()) return new JsonArray();
            current = currentObject.get(key);
        }
        return current != null && current.isJsonArray() ? current.getAsJsonArray() : new JsonArray();
    }

    private static String string(JsonObject object, String key) {
        try {
            if (object == null || !object.has(key) || object.get(key).isJsonNull()) return "";
            return object.get(key).getAsString();
        } catch (Throwable e) {
            return "";
        }
    }

    private static int integer(JsonObject object, String key) {
        try {
            if (object == null || !object.has(key) || object.get(key).isJsonNull()) return 0;
            return object.get(key).getAsInt();
        } catch (Throwable e) {
            return 0;
        }
    }

    private static double number(JsonObject object, String key) {
        try {
            if (object == null || !object.has(key) || object.get(key).isJsonNull()) return 0;
            return object.get(key).getAsDouble();
        } catch (Throwable e) {
            return 0;
        }
    }

    private static boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }

    private record Candidate(String url, Orientation orientation, long pixels, double voteAverage, int voteCount, int sourceRank) {
    }
}
