package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.fragment.app.FragmentActivity;

import androidx.leanback.widget.HorizontalGridView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.TmdbConfig;
import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.service.TmdbService;
import com.fongmi.android.tv.ui.custom.CustomEditText;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 261124 首页 V2 的「TMDB 手动匹配」弹窗。
 *
 * <p>卡片行聚焦时按方向下键调出：先把剧名清洗成关键词，左侧 30 键自绘键盘（6 列）+ 季数按钮 +
 * 搜索按钮，右侧是扳机结果候选横列表；选中候选即回调首页用它重取 hero（剧照 / logo / 简介 / 评分）。
 */
public class TmdbMatchDialog {

    public interface Listener {
        void onMatched(Vod vod, TmdbItem item, int season);
    }

    private static final int KEY_LEFT = -1;
    private static final int KEY_RIGHT = -2;
    private static final int KEY_BACK = -3;
    private static final int KEY_SEARCH = -4;

    private static final Pattern SEASON = Pattern.compile(
            "(?:第\\s*([0-9一二三四五六七八九十百零两]+)\\s*季|season\\s*(\\d{1,2})|s(\\d{1,2}))",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BRACKET = Pattern.compile("[（(\\[【][^）)\\]】]*[）)\\]】]");
    private static final Pattern QUALITY = Pattern.compile(
            "(?i)(4k|2160p|1080p|1080i|720p|hdtv|bluray|bd|web-dl|webdl|h26[45]|x26[45]|hevc|dts|ac3|aac|hdr|60fps|remux|高清|超清|蓝光)");
    private static final Pattern EXTRA = Pattern.compile(
            "(全集|完结季|最终季|终季|完结篇|完结|已完结|花絮|预告|台版|港版|国语|粤语|中字|修复版|未删减|精校版|CCTV\\d*|更新至\\d+集|共\\d+集|第\\d{1,4}集|\\d{1,4}集)");
    private static final Pattern YEAR = Pattern.compile("\\b(19|20)\\d{2}\\b");
    private static final Pattern PUNCT = Pattern.compile("[：:·\\-_+.,、|/\\\\\"'`~！!@#={}&]");
    private static final Pattern SPACE = Pattern.compile("\\s+");

    private final Handler main = new Handler(Looper.getMainLooper());
    private final TmdbService service = new TmdbService();
    private final List<TmdbItem> results = new ArrayList<>();
    private Vod vod;
    private Listener listener;
    private Dialog dialog;
    private CustomEditText keyword;
    private TextView seasonBtn;
    private TextView resultCount;
    private TextView empty;
    private HorizontalGridView candidate;
    private MatchAdapter matchAdapter;
    private KeyAdapter keyAdapter;
    private SuggestAdapter suggestAdapter;
    private int season = 1;
    private boolean loading;

    public static TmdbMatchDialog create() {
        return new TmdbMatchDialog();
    }

    public TmdbMatchDialog vod(Vod vod) {
        this.vod = vod;
        return this;
    }

    public TmdbMatchDialog listener(Listener listener) {
        this.listener = listener;
        return this;
    }

    public void show(FragmentActivity activity) {
        if (activity == null || activity.isFinishing()) return;
        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_tmdb_match);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.72f;
            window.setAttributes(lp);
            window.setGravity(Gravity.CENTER);
            DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
            int width = Math.round(Math.min(metrics.widthPixels - dp(activity, 48), dp(activity, 880)));
            window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
            // 键盘是自己画的，别让系统输入法弹出来抢焦点
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        keyword = dialog.findViewById(R.id.tmdbKeyword);
        seasonBtn = dialog.findViewById(R.id.tmdbSeason);
        resultCount = dialog.findViewById(R.id.tmdbResultCount);
        empty = dialog.findViewById(R.id.tmdbEmpty);
        candidate = dialog.findViewById(R.id.tmdbCandidate);
        bindKeyboard();
        bindSuggestions();
        bindCandidate();
        bindActions();
        fillInitial();
        dialog.show();
        keyword.post(() -> {
            keyword.requestFocus();
            keyword.setSelection(keyword.getText() == null ? 0 : keyword.getText().length());
        });
    }

    private void bindKeyboard() {
        RecyclerView keyboard = dialog.findViewById(R.id.tmdbKeyboard);
        keyboard.setLayoutManager(new GridLayoutManager(keyboard.getContext(), 6));
        keyboard.setAdapter(keyAdapter = new KeyAdapter());
        List<Object> keys = new ArrayList<>();
        keys.add(KEY_LEFT);
        keys.add(KEY_RIGHT);
        keys.add(KEY_BACK);
        keys.add(KEY_SEARCH);
        for (char c = 'A'; c <= 'Z'; c++) keys.add(String.valueOf(c));
        keyAdapter.setKeys(keys);
    }

    private void bindSuggestions() {
        RecyclerView suggestion = dialog.findViewById(R.id.tmdbSuggestion);
        suggestion.setLayoutManager(new LinearLayoutManager(suggestion.getContext(), RecyclerView.HORIZONTAL, false));
        suggestion.setAdapter(suggestAdapter = new SuggestAdapter());
    }

    private void bindCandidate() {
        matchAdapter = new MatchAdapter();
        candidate.setLayoutManager(new LinearLayoutManager(candidate.getContext(), RecyclerView.HORIZONTAL, false));
        candidate.setAdapter(matchAdapter);
        candidate.setHorizontalSpacing(dp(candidate.getContext(), 8));
        candidate.setRowHeight(dp(candidate.getContext(), 200));
    }

    private void bindActions() {
        keyword.setShowSoftInputOnFocus(false);
        seasonBtn.setText(String.valueOf(season));
        seasonBtn.setOnClickListener(v -> {
            season = season >= 20 ? 1 : season + 1;
            seasonBtn.setText(String.valueOf(season));
        });
        dialog.findViewById(R.id.tmdbSearch).setOnClickListener(v -> search());
        keyword.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                focusFirstKey();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                search();
                return true;
            }
            return false;
        });
    }

    private void focusFirstKey() {
        RecyclerView keyboard = dialog.findViewById(R.id.tmdbKeyboard);
        if (keyboard == null) return;
        keyboard.post(() -> {
            RecyclerView.ViewHolder holder = keyboard.findViewHolderForAdapterPosition(0);
            if (holder != null) holder.itemView.requestFocus();
            else keyboard.requestFocus();
        });
    }

    private void fillInitial() {
        String name = vod == null ? "" : vod.getName();
        keyword.setText(name);
        keyword.setSelection(name.length());
        season = parseSeason(name);
        seasonBtn.setText(String.valueOf(season));
        List<String> words = suggestionsFor(name);
        suggestAdapter.setItems(words);
    }

    private void fillSuggestions() {
        suggestAdapter.setItems(suggestionsFor(keyword.getText().toString().trim()));
    }

    private void search() {
        if (loading) return;
        String kw = keyword.getText().toString().trim();
        if (TextUtils.isEmpty(kw)) return;
        setLoading(true);
        new Thread(() -> {
            List<TmdbItem> items;
            try {
                items = service.search(kw, TmdbConfig.effectiveCurrent());
            } catch (Throwable e) {
                items = new ArrayList<>();
            }
            List<TmdbItem> out = items == null ? new ArrayList<>() : new ArrayList<>(items);
            main.post(() -> {
                if (dialog == null || !dialog.isShowing()) return;
                setLoading(false);
                applyResults(out);
            });
        }).start();
    }

    private void applyResults(List<TmdbItem> items) {
        results.clear();
        results.addAll(items);
        
        matchAdapter.setItems(items);
        resultCount.setText(String.format(Locale.US, "%d 个条目", items.size()));
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        candidate.setVisibility(items.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        if (!items.isEmpty()) {
            candidate.post(() -> {
                RecyclerView.ViewHolder holder = candidate.findViewHolderForAdapterPosition(0);
                if (holder != null) holder.itemView.requestFocus();
                else candidate.requestFocus();
            });
        }
    }

    private void setLoading(boolean value) {
        loading = value;
        resultCount.setText(value ? "搜索中…" : "");
        empty.setVisibility(View.GONE);
    }

    private void insert(String text) {
        int start = Math.max(0, keyword.getSelectionStart());
        if (start > keyword.getText().length()) start = keyword.getText().length();
        keyword.getText().insert(start, text);
        keyword.setSelection(start + text.length());
        fillSuggestions();
    }

    private void backspace() {
        int start = keyword.getSelectionStart();
        int end = keyword.getSelectionEnd();
        if (start != end) {
            keyword.getText().delete(Math.min(start, end), Math.max(start, end));
        } else if (start > 0) {
            keyword.getText().delete(start - 1, start);
        } else {
            return;
        }
        fillSuggestions();
    }

    private void move(int delta) {
        int position = keyword.getSelectionStart() + delta;
        position = Math.max(0, Math.min(position, keyword.getText().length()));
        keyword.setSelection(position);
    }

    /** 261124 m0()：把剧名清洗成能命中 TMDB 的关键词。 */
    private String clean(String name) {
        if (TextUtils.isEmpty(name)) return "";
        String out = name.trim();
        out = BRACKET.matcher(out).replaceAll(" ");
        out = SEASON.matcher(out).replaceAll(" ");
        out = QUALITY.matcher(out).replaceAll(" ");
        out = EXTRA.matcher(out).replaceAll(" ");
        out = YEAR.matcher(out).replaceAll(" ");
        out = PUNCT.matcher(out).replaceAll(" ");
        out = SPACE.matcher(out).replaceAll(" ").trim();
        return out;
    }

    private List<String> suggestionsFor(String name) {
        Set<String> out = new LinkedHashSet<>();
        String cleaned = clean(name);
        if (!TextUtils.isEmpty(cleaned)) out.add(cleaned);
        Matcher matcher = YEAR.matcher(name == null ? "" : name);
        if (matcher.find() && !TextUtils.isEmpty(cleaned)) out.add(cleaned + " " + matcher.group());
        if (!TextUtils.isEmpty(name)) out.add(name.trim());
        return new ArrayList<>(out);
    }

    private int parseSeason(String name) {
        if (TextUtils.isEmpty(name)) return 1;
        Matcher matcher = SEASON.matcher(name);
        if (!matcher.find()) return 1;
        for (int i = 1; i <= matcher.groupCount(); i++) {
            String value = matcher.group(i);
            if (TextUtils.isEmpty(value)) continue;
            int number = chineseNumber(value);
            if (number > 0) return number;
            try {
                return Integer.parseInt(value);
            } catch (Throwable ignored) {
            }
        }
        return 1;
    }

    private int chineseNumber(String value) {
        String digits = "零一二三四五六七八九";
        if (value.length() == 1) {
            int index = digits.indexOf(value.charAt(0));
            return index;
        }
        if ("十".equals(value)) return 10;
        if (value.startsWith("十")) return 10 + Math.max(0, digits.indexOf(value.charAt(1)));
        if (value.endsWith("十")) return Math.max(0, digits.indexOf(value.charAt(0))) * 10;
        if (value.contains("十")) {
            int index = value.indexOf("十");
            int high = digits.indexOf(value.charAt(index - 1));
            int low = index + 1 < value.length() ? digits.indexOf(value.charAt(index + 1)) : 0;
            return high * 10 + Math.max(0, low);
        }
        return 0;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private class KeyAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        private static final int TYPE_TEXT = 0;
        private static final int TYPE_ICON = 1;
        private final List<Object> keys = new ArrayList<>();

        void setKeys(List<Object> keys) {
            this.keys.clear();
            this.keys.addAll(keys);
            notifyDataSetChanged();
        }

        @Override
        public int getItemViewType(int position) {
            return keys.get(position) instanceof Integer ? TYPE_ICON : TYPE_TEXT;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_ICON) return new IconHolder(inflater.inflate(R.layout.item_tmdb_key_icon, parent, false));
            return new TextHolder(inflater.inflate(R.layout.item_tmdb_key_text, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Object key = keys.get(position);
            if (holder instanceof IconHolder) {
                IconHolder icon = (IconHolder) holder;
                int action = (Integer) key;
                icon.icon.setImageResource(iconRes(action));
                icon.icon.setOnClickListener(v -> {
                    if (action == KEY_BACK) backspace();
                    else if (action == KEY_SEARCH) search();
                    else move(action == KEY_LEFT ? -1 : 1);
                });
            } else if (holder instanceof TextHolder) {
                TextHolder text = (TextHolder) holder;
                String letter = (String) key;
                text.text.setText(letter);
                text.text.setOnClickListener(v -> insert(letter));
            }
        }

        private int iconRes(int action) {
            if (action == KEY_LEFT) return R.drawable.ic_keyboard_left;
            if (action == KEY_RIGHT) return R.drawable.ic_keyboard_right;
            if (action == KEY_BACK) return R.drawable.ic_keyboard_back;
            return R.drawable.ic_keyboard_search;
        }

        @Override
        public int getItemCount() {
            return keys.size();
        }

        class TextHolder extends RecyclerView.ViewHolder {
            final TextView text;

            TextHolder(View view) {
                super(view);
                text = view.findViewById(R.id.tmdbKeyText);
            }
        }

        class IconHolder extends RecyclerView.ViewHolder {
            final ImageView icon;

            IconHolder(View view) {
                super(view);
                icon = view.findViewById(R.id.tmdbKeyIcon);
            }
        }
    }

    private class SuggestAdapter extends RecyclerView.Adapter<SuggestAdapter.Holder> {

        private final List<String> items = new ArrayList<>();

        void setItems(List<String> values) {
            items.clear();
            items.addAll(values);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_tmdb_suggestion, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            String word = items.get(position);
            holder.text.setText(word);
            holder.text.setOnClickListener(v -> {
                keyword.setText(word);
                keyword.setSelection(word.length());
                search();
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final TextView text;

            Holder(View view) {
                super(view);
                text = view.findViewById(R.id.tmdbSuggestText);
            }
        }
    }

    private class MatchAdapter extends RecyclerView.Adapter<MatchHolder> {

        private final List<TmdbItem> items = new ArrayList<>();

        void setItems(List<TmdbItem> values) {
            items.clear();
            items.addAll(values);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public MatchHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new MatchHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_tmdb_match, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull MatchHolder holder, int position) {
            TmdbItem data = items.get(position);
            holder.title.setText(data.getTitle());
            holder.type.setText(data.isTv() ? "TV" : "MOV");
            String subtitle = data.getSubtitle();
            Matcher matcher = YEAR.matcher(subtitle == null ? "" : subtitle);
            boolean hasYear = matcher.find();
            holder.year.setText(hasYear ? matcher.group() : "");
            holder.year.setVisibility(hasYear ? View.VISIBLE : View.GONE);
            holder.meta.setText(TextUtils.isEmpty(subtitle) ? (data.isTv() ? "剧集" : "电影") : subtitle);
            Glide.with(holder.image.getContext()).load(data.getPosterUrl()).dontAnimate().into(holder.image);
            holder.itemView.setOnClickListener(v -> {
                if (listener != null) listener.onMatched(vod, data, season);
                dismiss();
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    private class MatchHolder extends RecyclerView.ViewHolder {

        final ImageView image;
        final TextView type;
        final TextView year;
        final TextView title;
        final TextView meta;

        MatchHolder(View view) {
            super(view);
            image = view.findViewById(R.id.tmdbItemImage);
            type = view.findViewById(R.id.tmdbItemType);
            year = view.findViewById(R.id.tmdbItemYear);
            title = view.findViewById(R.id.tmdbItemTitle);
            meta = view.findViewById(R.id.tmdbItemMeta);
        }
    }

    private void dismiss() {
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        dialog = null;
    }

    public List<TmdbItem> getResults() {
        return new ArrayList<>(results);
    }
}
