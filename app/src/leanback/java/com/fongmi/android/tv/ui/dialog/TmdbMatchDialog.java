package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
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
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.Presenter;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.TmdbConfig;
import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.bean.Word;
import com.fongmi.android.tv.event.ServerEvent;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.service.TmdbService;
import com.fongmi.android.tv.ui.custom.CustomEditText;
import com.fongmi.android.tv.utils.QRCode;
import com.fongmi.android.tv.utils.SearchSuggest;
import com.github.catvod.net.OkHttp;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Response;

/**
 * 261124 首页 V2 的「TMDB 手动匹配」弹窗（一比一移植）。
 *
 * <p>卡片行聚焦时按方向下键调出：键盘第 4 个图标键（二维码）扫码可让手机端输入关键词，
 * 上/下方向键直接加减季数；候选行是 leanback HorizontalGridView，聚焦卡按 1.08 放大。
 * 窗口宽度为屏宽 82%，不压暗背景、无窗口动画——与 261124 一致。
 */
public class TmdbMatchDialog {

    public interface Listener {
        void onMatched(Vod vod, TmdbItem item, int season);
    }

    private static final int KEY_LEFT = -1;
    private static final int KEY_RIGHT = -2;
    private static final int KEY_BACK = -3;
    private static final int KEY_QR = -4;
    private static final int SUGGEST_DELAY = 300;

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
    private androidx.appcompat.widget.AppCompatImageView searchBtn;
    private TextView empty;
    private RecyclerView suggestion;
    private RecyclerView keyboard;
    private HorizontalGridView candidate;
    private ArrayObjectAdapter candidateAdapter;
    private View qrPanel;
    private ImageView qrCode;
    private TextView qrBack;
    private KeyAdapter keyAdapter;
    private SuggestAdapter suggestAdapter;
    private int season = 1;
    private boolean loading;
    /** 打开弹窗后的第一次搜索结果自动聚焦候选第一张（之后输入/翻季数不再抢焦点）。 */
    private boolean focusFirstResult = true;
    private int searchSeq;
    private int suggestSeq;
    private Runnable suggestTask;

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
            // 261124: gh.T() 里 clearFlags(FLAG_DIM_BEHIND) + setWindowAnimations(0)，弹窗不压暗、无动画
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setWindowAnimations(0);
            window.setGravity(Gravity.CENTER);
            DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
            // 261124: gh.d0(0.82f) 是窗口宽度占屏比，不是压暗
            int width = Math.round(metrics.widthPixels * 0.82f);
            window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        keyword = dialog.findViewById(R.id.tmdbKeyword);
        seasonBtn = dialog.findViewById(R.id.tmdbSeason);
        searchBtn = dialog.findViewById(R.id.tmdbSearch);
        resultCount = dialog.findViewById(R.id.tmdbResultCount);
        empty = dialog.findViewById(R.id.tmdbEmpty);
        suggestion = dialog.findViewById(R.id.tmdbSuggestion);
        keyboard = dialog.findViewById(R.id.tmdbKeyboard);
        candidate = dialog.findViewById(R.id.tmdbCandidate);
        qrPanel = dialog.findViewById(R.id.tmdbQrPanel);
        qrCode = dialog.findViewById(R.id.tmdbQrCode);
        qrBack = dialog.findViewById(R.id.tmdbQrBack);
        bindKeyboard();
        bindSuggestions();
        bindCandidate();
        bindActions();
        fillInitial();
        EventBus.getDefault().register(this);
        dialog.setOnDismissListener(d -> unregister());
        dialog.show();
        keyword.post(() -> {
            keyword.requestFocus();
            keyword.setSelection(keyword.getText() == null ? 0 : keyword.getText().length());
        });
    }

    private void unregister() {
        try {
            EventBus.getDefault().unregister(this);
        } catch (Throwable ignored) {
        }
    }

    private void bindKeyboard() {
        keyboard.setLayoutManager(new GridLayoutManager(keyboard.getContext(), 6));
        keyboard.setAdapter(keyAdapter = new KeyAdapter());
        List<Object> keys = new ArrayList<>();
        keys.add(KEY_LEFT);
        keys.add(KEY_RIGHT);
        keys.add(KEY_BACK);
        keys.add(KEY_QR);
        for (char c = 'A'; c <= 'Z'; c++) keys.add(String.valueOf(c));
        keyAdapter.setKeys(keys);
    }

    private void bindSuggestions() {
        suggestion.setLayoutManager(new LinearLayoutManager(suggestion.getContext(), RecyclerView.HORIZONTAL, false));
        suggestion.setAdapter(suggestAdapter = new SuggestAdapter());
    }

    private void bindCandidate() {
        candidate.setHorizontalSpacing(dp(8));
        candidateAdapter = new ArrayObjectAdapter(new MatchPresenter());
        candidate.setAdapter(new ItemBridgeAdapter(candidateAdapter));
    }

    private void bindActions() {
        keyword.setShowSoftInputOnFocus(false);
        keyword.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                scheduleSuggest();
            }
        });
        keyword.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                searchNow();
                return true;
            }
            return false;
        });
        seasonBtn.setOnClickListener(v -> changeSeason(1));
        seasonBtn.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                changeSeason(1);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                changeSeason(-1);
                return true;
            }
            if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) && event.getRepeatCount() > 0) {
                setSeason(0);
                return true;
            }
            return false;
        });
        searchBtn.setOnClickListener(v -> searchNow());
        searchBtn.setOnLongClickListener(v -> {
            resetKeyword();
            return true;
        });
        searchBtn.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) && event.getRepeatCount() > 0) {
                resetKeyword();
                return true;
            }
            return false;
        });
        qrBack.setOnClickListener(v -> hideQr());
    }

    private void fillInitial() {
        String name = vod == null ? "" : vod.getName();
        keyword.setText(name);
        keyword.setSelection(keyword.getText() == null ? 0 : keyword.getText().length());
        season = parseSeason(name);
        seasonBtn.setText(String.valueOf(season));
        resultCount.setText("输入关键词后点击右侧搜索按钮");
        suggestAdapter.setItems(suggestionsFor(name));
        // 261124 打开弹窗即用当前剧名搜索一次
        if (!TextUtils.isEmpty(name.trim())) searchNow();
    }

    private String text() {
        return keyword == null ? "" : keyword.getText().toString().trim();
    }

    private void scheduleSuggest() {
        if (suggestTask != null) main.removeCallbacks(suggestTask);
        suggestTask = this::loadSuggest;
        main.postDelayed(suggestTask, SUGGEST_DELAY);
    }

    /** 261124 的 I0：爱奇艺联想接口，失败回退本地规则词。 */
    private void loadSuggest() {
        String kw = text();
        if (TextUtils.isEmpty(kw)) {
            suggestAdapter.setItems(new ArrayList<>());
            return;
        }
        suggestAdapter.setItems(suggestionsFor(kw));
        int seq = ++suggestSeq;
        OkHttp.newCall(SearchSuggest.iqiyiUrl(kw)).enqueue(new Callback() {
            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                String body = response.body() == null ? "" : response.body().string();
                List<String> words = new ArrayList<>();
                if (!TextUtils.isEmpty(body)) {
                    for (Word.Data item : SearchSuggest.parseIqiyi(body)) {
                        String title = item.getTitle();
                        if (TextUtils.isEmpty(title)) continue;
                        if (words.contains(title)) continue;
                        words.add(title);
                        if (words.size() >= 10) break;
                    }
                }
                main.post(() -> {
                    if (seq != suggestSeq || dialog == null || !dialog.isShowing()) return;
                    suggestAdapter.setItems(words.isEmpty() ? suggestionsFor(kw) : words);
                });
            }

            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                main.post(() -> {
                    if (seq != suggestSeq || dialog == null || !dialog.isShowing()) return;
                    suggestAdapter.setItems(suggestionsFor(kw));
                });
            }
        });
    }

    /** 261124 的 i0：立刻用当前关键词搜索。 */
    private void searchNow() {
        String kw = text();
        if (TextUtils.isEmpty(kw)) return;
        final int seq = ++searchSeq;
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
                if (seq != searchSeq || dialog == null || !dialog.isShowing()) return;
                setLoading(false);
                applyResults(out);
            });
        }).start();
    }

    /** 261124 的 k0：把关键词重置回清洗后的剧名并重搜。 */
    private void resetKeyword() {
        String name = vod == null ? "" : vod.getName();
        String cleaned = clean(name);
        keyword.setText(TextUtils.isEmpty(cleaned) ? name : cleaned);
        keyword.setSelection(keyword.getText() == null ? 0 : keyword.getText().length());
        searchNow();
    }

    private void applyResults(List<TmdbItem> items) {
        results.clear();
        results.addAll(items);
        candidateAdapter.clear();
        candidateAdapter.addAll(0, items);
        resultCount.setText(String.format(Locale.US, "%d 个条目", items.size()));
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        candidate.setVisibility(items.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        if (items.isEmpty()) return;
        // 261124：弹窗打开即搜，首个结果回来焦点直接落到候选第一张（红框聚焦），
        // 之后的输入/翻季数搜索不再抢焦点，免得打字被打断
        candidate.post(() -> {
            if (dialog == null || !dialog.isShowing() || candidate.getChildCount() == 0) return;
            if (focusFirstResult) {
                focusFirstResult = false;
                candidate.setSelectedPosition(0);
                candidate.requestFocus();
            } else {
                int position = candidate.getSelectedPosition();
                if (position < 0 || position >= items.size()) candidate.setSelectedPosition(0);
            }
        });
    }

    private void setLoading(boolean value) {
        loading = value;
        resultCount.setText(value ? "搜索中…" : "");
        empty.setVisibility(View.GONE);
    }

    private void changeSeason(int delta) {
        setSeason(season + delta);
    }

    private void setSeason(int value) {
        season = Math.max(0, Math.min(50, value));
        if (seasonBtn != null) seasonBtn.setText(String.valueOf(season));
    }

    private void insert(String text) {
        int start = Math.max(0, keyword.getSelectionStart());
        if (start > keyword.getText().length()) start = keyword.getText().length();
        keyword.getText().insert(start, text);
        keyword.setSelection(start + text.length());
    }

    private void backspace() {
        int start = keyword.getSelectionStart();
        int end = keyword.getSelectionEnd();
        if (start != end) {
            keyword.getText().delete(Math.min(start, end), Math.max(start, end));
        } else if (start > 0) {
            keyword.getText().delete(start - 1, start);
        }
    }

    private void move(int delta) {
        int position = keyword.getSelectionStart() + delta;
        position = Math.max(0, Math.min(position, keyword.getText().length()));
        keyword.setSelection(position);
    }

    private void focusFirstKey() {
        if (keyboard == null) return;
        keyboard.post(() -> {
            RecyclerView.ViewHolder holder = keyboard.findViewHolderForAdapterPosition(0);
            if (holder != null) holder.itemView.requestFocus();
            else keyboard.requestFocus();
        });
    }

    /** 261124: 键盘 ic_qr 键 → 140px 二维码 + 隐藏建议条 + 隐藏键盘面板（焦点到「返回键盘」）。 */
    private void showQr() {
        if (qrPanel == null || qrPanel.getVisibility() == View.VISIBLE) return;
        String url = Server.get().getAddress() + "?tab=4&tmdb=1";
        Bitmap bitmap = QRCode.getBitmap(url, 140, 0);
        if (bitmap == null) return;
        qrCode.setImageBitmap(bitmap);
        suggestion.setVisibility(View.GONE);
        keyboard.setVisibility(View.GONE);
        qrPanel.setVisibility(View.VISIBLE);
        qrBack.requestFocus();
        if (dialog != null) dialog.setCancelable(false);
        setCandidateNextFocusLeft(R.id.tmdbQrCode);
    }

    /** 261124 的 h0：收起二维码面板，恢复弹窗可取消，焦点回搜索键。 */
    private void hideQr() {
        if (qrPanel == null) return;
        qrPanel.setVisibility(View.GONE);
        keyboard.setVisibility(View.VISIBLE);
        suggestion.setVisibility(View.VISIBLE);
        qrCode.setImageDrawable(null);
        if (dialog != null) dialog.setCancelable(true);
        searchBtn.requestFocus();
        setCandidateNextFocusLeft(View.NO_ID);
    }

    private void setCandidateNextFocusLeft(int id) {
        if (candidate == null) return;
        for (int i = 0; i < candidate.getChildCount(); i++) {
            View child = candidate.getChildAt(i);
            if (child != null) child.setNextFocusLeftId(id);
        }
    }

    /** 261124 的 m0：把剧名清洗成能命中 TMDB 的关键词。 */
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
        if (!TextUtils.isEmpty(name) && !TextUtils.isEmpty(name.trim())) out.add(name.trim());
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

    private int dp(int value) {
        Context context = keyword == null ? null : keyword.getContext();
        if (context == null) return value;
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /** 261124 onServerEvent：手机端（?tab=4&tmdb=1）扫码输入的关键词回传。 */
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onServerEvent(ServerEvent event) {
        if (event == null || event.type() != ServerEvent.Type.SETTING) return;
        if (dialog == null || !dialog.isShowing() || keyword == null) return;
        String text = event.text() == null ? "" : event.text().trim();
        if (TextUtils.isEmpty(text)) return;
        keyword.setText(text);
        keyword.setSelection(text.length());
        hideQr();
        searchNow();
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
                    else if (action == KEY_QR) showQr();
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
            return R.drawable.ic_qr;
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
            if (values != null) items.addAll(values);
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
                searchNow();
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

    /** 261124 lh3：候选卡；聚焦 1.08 放大 + translationZ 5（不额外画描边）。 */
    private class MatchPresenter extends Presenter {

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_tmdb_match, parent, false);
            view.setFocusable(true);
            view.setFocusableInTouchMode(true);
            view.setOnFocusChangeListener((v, hasFocus) -> {
                v.setScaleX(hasFocus ? 1.08f : 1f);
                v.setScaleY(hasFocus ? 1.08f : 1f);
                v.setTranslationZ(hasFocus ? dp(5) : 0f);
            });
            return new MatchHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, Object item) {
            MatchHolder match = (MatchHolder) holder;
            TmdbItem data = (TmdbItem) item;
            match.title.setText(data.getTitle());
            match.type.setText(data.isTv() ? "TV" : "MOV");
            String subtitle = data.getSubtitle();
            Matcher matcher = YEAR.matcher(subtitle == null ? "" : subtitle);
            boolean hasYear = matcher.find();
            match.year.setText(hasYear ? matcher.group() : "");
            match.year.setVisibility(hasYear ? View.VISIBLE : View.GONE);
            match.meta.setText(TextUtils.isEmpty(subtitle) ? (data.isTv() ? "剧集" : "电影") : subtitle);
            Glide.with(match.image.getContext()).load(data.getPosterUrl()).dontAnimate().into(match.image);
            match.view.setOnClickListener(v -> {
                if (listener != null) listener.onMatched(vod, data, season);
                dismiss();
            });
        }

        @Override
        public void onUnbindViewHolder(@NonNull ViewHolder holder) {
        }
    }

    private class MatchHolder extends Presenter.ViewHolder {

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
        unregister();
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        dialog = null;
    }

    public List<TmdbItem> getResults() {
        return new ArrayList<>(results);
    }
}
