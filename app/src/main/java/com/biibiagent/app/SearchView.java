package com.biibiagent.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class SearchView extends FrameLayout {
    private final ResultAdapter adapter;
    private final BiliApi api;
    private final FrameLayout contentHost;
    private final Context context;
    private final ImageView clear;
    private final EditText field;
    private final FrostedBackdropView headerBlur;
    private final View headerTint;
    private final List<String> hot;
    private int hotAttempts;
    private boolean hotLoaded;
    private boolean hotLoading;
    private final RecyclerView list;
    private final Handler main;
    private int mode;
    private final Runnable onClose;
    private final OnOpen onOpen;
    private final ExecutorService pool;
    private final TextView status;
    private final Runnable suggestRunnable;
    private final SuggestionAdapter suggestionAdapter;
    private final RecyclerView suggestionList;
    private int token;
    private final FrameLayout top;
    private int topInset;
    private final Runnable focusRunnable = new Runnable() {
        @Override
        public void run() {
            SearchView.this.lambda$focus$3();
        }
    };

    interface OnOpen {
        void open(VideoItem videoItem);
    }

    SearchView(Context context, BiliApi api, OnOpen onOpen, Runnable onClose) {
        super(context);
        this.topInset = 0;
        this.pool = Executors.newSingleThreadExecutor();
        this.main = new Handler(Looper.getMainLooper());
        this.suggestRunnable = new Runnable() {
        final SearchView f$0 = SearchView.this; // from class: com.biibiagent.app.SearchView$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.suggestNow();
            }
        };
        this.hot = new ArrayList();
        this.hotAttempts = 0;
        this.hotLoaded = false;
        this.hotLoading = false;
        this.mode = 0;
        this.token = 0;
        this.context = context;
        this.api = api;
        this.onOpen = onOpen;
        this.onClose = onClose;
        setBackgroundColor(NativeTheme.background(context));
        setClickable(true);
        this.topInset = statusBarHeight(context);
        this.top = new FrameLayout(context);
        this.top.setPadding(NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 6.0f), NativeTheme.dp(context, 10.0f), 0);
        addView(this.top, new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 72.0f)));
        FrameLayout searchGlass = new FrameLayout(context);
        searchGlass.setBackground(NativeTheme.rounded(NativeTheme.surface(context), NativeTheme.dp(context, 10.0f)));
        FrameLayout.LayoutParams glassParams = new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 60.0f));
        this.top.addView(searchGlass, glassParams);
        ImageView magnifier = new ImageView(context);
        magnifier.setImageResource(R.drawable.ic_nav_search);
        magnifier.setColorFilter(NativeTheme.tertiary(context));
        FrameLayout.LayoutParams magParams = new FrameLayout.LayoutParams(NativeTheme.dp(context, 22.0f), NativeTheme.dp(context, 22.0f));
        magParams.gravity = 8388627;
        magParams.leftMargin = NativeTheme.dp(context, 16.0f);
        searchGlass.addView(magnifier, magParams);
        this.field = new EditText(context);
        this.field.setSingleLine(true);
        this.field.setHint("搜索视频 / UP");
        this.field.setTextColor(NativeTheme.foreground(context));
        this.field.setHintTextColor(NativeTheme.tertiary(context));
        this.field.setTextSize(2, 16.0f);
        this.field.setTypeface(NativeTheme.bodyTypeface());
        this.field.setImeOptions(3);
        this.field.setPadding(NativeTheme.dp(context, 46.0f), 0, NativeTheme.dp(context, 52.0f), 0);
        this.field.setBackgroundColor(0);
        searchGlass.addView(this.field, new FrameLayout.LayoutParams(-1, -1));
        this.clear = new ImageView(context);
        this.clear.setImageResource(R.drawable.ic_input_clear);
        this.clear.setColorFilter(NativeTheme.secondary(context));
        this.clear.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        this.clear.setPadding(NativeTheme.dp(context, 11.0f), NativeTheme.dp(context, 11.0f),
                NativeTheme.dp(context, 11.0f), NativeTheme.dp(context, 11.0f));
        this.clear.setBackgroundColor(0);
        this.clear.setContentDescription("清空搜索");
        this.clear.setClickable(true);
        this.clear.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                SearchView.this.clearSearchText();
            }
        });
        FrameLayout.LayoutParams clearParams = new FrameLayout.LayoutParams(
                NativeTheme.dp(context, 40.0f), NativeTheme.dp(context, 40.0f));
        clearParams.gravity = 8388629;
        clearParams.rightMargin = NativeTheme.dp(context, 6.0f);
        searchGlass.addView(this.clear, clearParams);
        this.status = new TextView(context);
        this.status.setTextColor(NativeTheme.secondary(context));
        this.status.setTextSize(2, 11.0f);
        this.status.setTypeface(NativeTheme.bodyTypeface());
        this.status.setGravity(17);
        this.status.setVisibility(8);
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(-2, -2);
        statusParams.gravity = 17;
        addView(this.status, statusParams);
        this.list = new RecyclerView(context);
        this.list.setLayoutManager(new LinearLayoutManager(context));
        this.list.setBackgroundColor(0);
        this.list.setClipToPadding(false);
        this.adapter = new ResultAdapter();
        this.list.setAdapter(this.adapter);
        this.suggestionList = new RecyclerView(context);
        this.suggestionList.setLayoutManager(new LinearLayoutManager(context));
        this.suggestionList.setBackgroundColor(0);
        this.suggestionList.setClipToPadding(false);
        this.suggestionAdapter = new SuggestionAdapter(context, new SuggestionAdapter.OnPick() {
        final SearchView f$0 = SearchView.this; // from class: com.biibiagent.app.SearchView$$ExternalSyntheticLambda2
            @Override // com.biibiagent.app.SearchView.SuggestionAdapter.OnPick
            public final void pick(String str) {
                this.f$0.lambda$new$0(str);
            }
        });
        this.suggestionList.setAdapter(this.suggestionAdapter);
        this.contentHost = new FrameLayout(context);
        this.contentHost.setBackgroundColor(NativeTheme.background(context));
        this.contentHost.addView(this.list, new FrameLayout.LayoutParams(-1, -1));
        this.contentHost.addView(this.suggestionList, new FrameLayout.LayoutParams(-1, -1));
        addView(this.contentHost, new FrameLayout.LayoutParams(-1, -1));
        this.headerBlur = new FrostedBackdropView(context);
        FrameLayout.LayoutParams headerBlurParams = new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 72.0f));
        headerBlurParams.gravity = 48;
        addView(this.headerBlur, headerBlurParams);
        this.headerBlur.setSource(this.contentHost);
        this.headerBlur.setFrameIntervalMs(45L);
        this.headerBlur.setBlurRadiusDp(44.0f);
        this.headerBlur.setGpuBlurEnabled(false);
        this.headerBlur.setFadeBottom(false);
        this.headerBlur.setSolidColor(NativeTheme.background(context));
        this.headerTint = new View(context);
        this.headerTint.setBackgroundColor(0);
        FrameLayout.LayoutParams headerTintParams = new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 72.0f));
        headerTintParams.gravity = 48;
        addView(this.headerTint, headerTintParams);
        this.top.bringToFront();
        this.status.bringToFront();
        this.field.addTextChangedListener(new TextWatcher() {
        final SearchView f$0 = SearchView.this; // from class: com.biibiagent.app.SearchView.1
            @Override // android.text.TextWatcher
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override // android.text.TextWatcher
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                SearchView.this.main.removeCallbacks(SearchView.this.suggestRunnable);
                SearchView.this.main.postDelayed(SearchView.this.suggestRunnable, 250L);
                SearchView.this.updateClearState();
            }

            @Override // android.text.TextWatcher
            public void afterTextChanged(Editable s) {
            }
        });
        this.field.setOnEditorActionListener(new TextView.OnEditorActionListener() {
        final SearchView f$0 = SearchView.this; // from class: com.biibiagent.app.SearchView$$ExternalSyntheticLambda3
            @Override // android.widget.TextView.OnEditorActionListener
            public final boolean onEditorAction(TextView textView, int i, KeyEvent keyEvent) {
                return this.f$0.lambda$new$1(textView, i, keyEvent);
            }
        });
        applySearchChrome();
        updateClearState();
        loadHot();
        setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
        final SearchView f$0 = SearchView.this; // from class: com.biibiagent.app.SearchView$$ExternalSyntheticLambda4
            @Override // android.view.View.OnApplyWindowInsetsListener
            public final WindowInsets onApplyWindowInsets(View view, WindowInsets windowInsets) {
                return this.f$0.lambda$new$2(view, windowInsets);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$0(String value) {
        final SearchView f$0 = SearchView.this;
        this.main.removeCallbacks(this.suggestRunnable);
        this.field.setText(value);
        this.field.setSelection(value.length());
        hideKeyboard();
        searchNow();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ boolean lambda$new$1(TextView v, int actionId, KeyEvent event) {
        final SearchView f$0 = SearchView.this;
        if (actionId == 3) {
            this.main.removeCallbacks(this.suggestRunnable);
            searchNow();
            hideKeyboard();
            return true;
        }
        return false;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ WindowInsets lambda$new$2(View v, WindowInsets insets) {
        final SearchView f$0 = SearchView.this;
        int insetTop = TopBlur.insetTop(this, insets);
        if (insetTop != this.topInset) {
            this.topInset = insetTop;
            applySearchChrome();
        }
        return insets;
    }

    private void applySearchChrome() {
        int headerHeight = this.topInset + NativeTheme.dp(this.context, 72.0f);
        this.top.setPadding(NativeTheme.dp(this.context, 10.0f), this.topInset + NativeTheme.dp(this.context, 6.0f), NativeTheme.dp(this.context, 10.0f), 0);
        FrameLayout.LayoutParams topParams = (FrameLayout.LayoutParams) this.top.getLayoutParams();
        topParams.height = headerHeight;
        this.top.setLayoutParams(topParams);
        FrameLayout.LayoutParams blurParams = (FrameLayout.LayoutParams) this.headerBlur.getLayoutParams();
        blurParams.height = headerHeight;
        this.headerBlur.setLayoutParams(blurParams);
        FrameLayout.LayoutParams tintParams = (FrameLayout.LayoutParams) this.headerTint.getLayoutParams();
        tintParams.height = headerHeight;
        this.headerTint.setLayoutParams(tintParams);
        this.list.setPadding(NativeTheme.dp(this.context, 10.0f), headerHeight, NativeTheme.dp(this.context, 10.0f), NativeTheme.dp(this.context, 108.0f));
        this.suggestionList.setPadding(0, headerHeight, 0, NativeTheme.dp(this.context, 108.0f));
    }

    void focus() {
        this.field.requestFocus();
        this.field.removeCallbacks(this.focusRunnable);
        this.field.postDelayed(this.focusRunnable, 120L);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$focus$3() {
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService("input_method");
        if (imm != null) {
            imm.showSoftInput(this.field, 1);
        }
    }

    void prepareForClose() {
        hideKeyboard();
        this.field.clearFocus();
    }

    private void updateClearState() {
        boolean hasText = this.field.getText().length() > 0;
        this.clear.setAlpha(hasText ? 1.0f : 0.45f);
    }

    private void clearSearchText() {
        this.main.removeCallbacks(this.suggestRunnable);
        this.token++;
        this.adapter.setItems(new ArrayList());
        this.status.setText("");
        this.status.setVisibility(8);
        this.mode = 0;
        this.field.setText("");
        this.field.setSelection(0);
        this.main.removeCallbacks(this.suggestRunnable);
        this.list.scrollToPosition(0);
        this.suggestionList.scrollToPosition(0);
        showHot();
        updateClearState();
        this.field.requestFocus();
    }

    void resetForClose() {
        this.token++;
        this.field.setText("");
        this.adapter.setItems(new ArrayList());
        this.status.setText("");
        this.status.setVisibility(8);
        this.mode = 0;
        this.list.scrollToPosition(0);
        this.suggestionList.scrollToPosition(0);
        showHot();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService("input_method");
        if (imm != null) {
            imm.hideSoftInputFromWindow(this.field.getWindowToken(), 0);
        }
    }

    private void loadHot() {
        if (this.hotLoaded) {
            if (this.field.getText().toString().trim().isEmpty()) {
                showHot();
                return;
            }
            return;
        }
        if (this.hotLoading) {
            return;
        }
        this.hotLoading = true;
        this.pool.execute(new Runnable() {
        final SearchView f$0 = SearchView.this; // from class: com.biibiagent.app.SearchView$$ExternalSyntheticLambda7
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadHot$5();
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadHot$5() {
        JSONArray array;
        JSONObject result = this.api.searchHot();
        final ArrayList<String> values = new ArrayList<>();
        if (result != null && result.optBoolean("ok", false) && (array = result.optJSONArray("items")) != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject row = array.optJSONObject(i);
                if (row != null) {
                    String keyword = row.optString("keyword", "");
                    if (!keyword.isEmpty()) {
                        values.add(keyword);
                    }
                }
            }
        }
        this.main.post(new Runnable() {
        final SearchView f$0 = SearchView.this; // from class: com.biibiagent.app.SearchView$$ExternalSyntheticLambda9
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadHot$4(values);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadHot$4(ArrayList values) {
        this.hotLoading = false;
        if (!values.isEmpty()) {
            this.hotLoaded = true;
            this.hotAttempts = 0;
            this.hot.clear();
            this.hot.addAll(values);
            if (this.field.getText().toString().trim().isEmpty() && this.mode == 0) {
                showHot();
            }
            return;
        }
        this.hotLoaded = false;
        if (this.hotAttempts < 3) {
            this.hotAttempts++;
            this.main.postDelayed(new Runnable() {
            final SearchView f$0 = SearchView.this;
                @Override // java.lang.Runnable
                public final void run() {
                    SearchView.this.loadHot();
                }
            }, 1200L * this.hotAttempts);
        }
    }

    private void showHot() {
        this.mode = 0;
        this.headerBlur.setSource(this.contentHost);
        this.suggestionAdapter.setItems(this.hot, true);
        this.suggestionList.setVisibility(0);
        this.list.setVisibility(8);
        this.status.setVisibility(8);
        if (this.hot.isEmpty() && !this.hotLoaded) {
            loadHot();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void suggestNow() {
        final String term = this.field.getText().toString().trim();
        if (term.isEmpty()) {
            showHot();
            return;
        }
        this.token++;
        final int current = this.token;
        this.pool.execute(new Runnable() {
        final SearchView f$0 = SearchView.this; // from class: com.biibiagent.app.SearchView$$ExternalSyntheticLambda5
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$suggestNow$7(term, current);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$suggestNow$7(final String term, final int current) {
        JSONArray array;
        JSONObject result = this.api.suggest(term);
        final ArrayList<String> values = new ArrayList<>();
        if (result != null && result.optBoolean("ok", false) && (array = result.optJSONArray("items")) != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject row = array.optJSONObject(i);
                if (row != null) {
                    String value = row.optString("value", "");
                    if (value.isEmpty()) {
                        value = row.optString("term", "");
                    }
                    if (!value.isEmpty()) {
                        values.add(value);
                    }
                }
            }
        }
        this.main.post(new Runnable() {
        final SearchView f$0 = SearchView.this; // from class: com.biibiagent.app.SearchView$$ExternalSyntheticLambda8
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$suggestNow$6(current, term, values);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$suggestNow$6(int current, String term, ArrayList values) {
        if (current != this.token || !this.field.getText().toString().trim().equals(term)) {
            return;
        }
        this.mode = 1;
        this.headerBlur.setSource(this.contentHost);
        this.suggestionAdapter.setItems(values, false);
        this.suggestionList.setVisibility(0);
        this.list.setVisibility(8);
        this.status.setVisibility(8);
    }

    private void showResultsMode() {
        this.mode = 2;
        this.headerBlur.setSource(this.contentHost);
        this.suggestionList.setVisibility(8);
        this.list.setVisibility(0);
    }

    private void searchNow() {
        this.main.removeCallbacks(this.suggestRunnable);
        final String term = this.field.getText().toString().trim();
        if (term.isEmpty()) {
            showHot();
            return;
        }
        this.token++;
        final int current = this.token;
        showResultsMode();
        this.adapter.setItems(new ArrayList());
        this.status.setText("搜索中…");
        this.status.setVisibility(0);
        this.pool.execute(new Runnable() {
        final SearchView f$0 = SearchView.this; // from class: com.biibiagent.app.SearchView$$ExternalSyntheticLambda6
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$searchNow$9(term, current);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$searchNow$9(String term, final int current) {
        JSONArray array;
        JSONObject result = this.api.search(term, 1);
        final ArrayList<VideoItem> rows = new ArrayList<>();
        if (result != null && result.optBoolean("ok", false) && (array = result.optJSONArray("items")) != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject row = array.optJSONObject(i);
                if (row != null) {
                    rows.add(VideoItem.from(row));
                }
            }
        }
        this.main.post(new Runnable() {
        final SearchView f$0 = SearchView.this; // from class: com.biibiagent.app.SearchView$$ExternalSyntheticLambda10
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$searchNow$8(current, rows);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    /* JADX WARN: Type inference fix 'apply assigned field type' failed
    java.lang.UnsupportedOperationException: ArgType.getObject(), call class: class jadx.core.dex.instructions.args.ArgType$PrimitiveArg
    	at jadx.core.dex.instructions.args.ArgType.getObject(ArgType.java:596)
    	at jadx.core.dex.attributes.nodes.ClassTypeVarsAttr.getTypeVarsMapFor(ClassTypeVarsAttr.java:35)
    	at jadx.core.dex.nodes.utils.TypeUtils.replaceClassGenerics(TypeUtils.java:177)
    	at jadx.core.dex.visitors.typeinference.FixTypesVisitor.insertExplicitUseCast(FixTypesVisitor.java:397)
    	at jadx.core.dex.visitors.typeinference.FixTypesVisitor.tryFieldTypeWithNewCasts(FixTypesVisitor.java:359)
    	at jadx.core.dex.visitors.typeinference.FixTypesVisitor.applyFieldType(FixTypesVisitor.java:309)
    	at jadx.core.dex.visitors.typeinference.FixTypesVisitor.visit(FixTypesVisitor.java:94)
     */
    public /* synthetic */ void lambda$searchNow$8(int i, ArrayList arrayList) {
        if (i != this.token) {
            return;
        }
        showResultsMode();
        this.adapter.setItems(arrayList);
        int i2 = 0;
        while (true) {
            boolean z = false;
            if (i2 >= Math.min(4, arrayList.size())) {
                break;
            }
            BiliApi biliApi = this.api;
            VideoItem videoItem = (VideoItem) arrayList.get(i2);
            int iQuality = NativeTheme.quality(getContext());
            if (i2 < 2) {
                z = true;
            }
            biliApi.prefetchPlayQuality(videoItem, iQuality, z);
            i2++;
        }
        this.status.setText(arrayList.isEmpty() ? "没有找到相关视频" : "");
        this.status.setVisibility(arrayList.isEmpty() ? 0 : 8);
    }

    void destroy() {
        this.token++;
        this.main.removeCallbacks(this.suggestRunnable);
        this.pool.shutdownNow();
    }

    private static int statusBarHeight(Context context) {
        int id = context.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? context.getResources().getDimensionPixelSize(id) : NativeTheme.dp(context, 24.0f);
    }

    /* JADX INFO: Access modifiers changed from: private */
    final class ResultAdapter extends RecyclerView.Adapter<ResultHolder> {
        private final List<VideoItem> items;

        private ResultAdapter() {
            this.items = new ArrayList();
        }

        void setItems(List<VideoItem> values) {
            this.items.clear();
            if (values != null) {
                this.items.addAll(values);
            }
            notifyDataSetChanged();
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public ResultHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            VideoRowView row = new VideoRowView(SearchView.this.context);
            RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(-1, -2);
            params.topMargin = NativeTheme.dp(SearchView.this.context, 6.0f);
            row.setLayoutParams(params);
            return new ResultHolder(row);
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public void onBindViewHolder(final ResultHolder holder, int position) {
            final VideoItem item = this.items.get(position);
            holder.row.setItem(item, new Runnable() {
        final ResultAdapter f$0 = ResultAdapter.this; // from class: com.biibiagent.app.SearchView$ResultAdapter$$ExternalSyntheticLambda0
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$onBindViewHolder$0(holder, item);
                }
            });
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$onBindViewHolder$0(ResultHolder holder, VideoItem item) {
            Haptics.tap(holder.row);
            SearchView.this.hideKeyboard();
            SearchView.this.onOpen.open(item);
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public int getItemCount() {
            return this.items.size();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    static final class SuggestionAdapter extends RecyclerView.Adapter<SuggestionAdapter.Holder> {
        private final Context context;
        private final OnPick onPick;
        private final List<String> items = new ArrayList();
        private boolean hot = false;

        interface OnPick {
            void pick(String str);
        }

        SuggestionAdapter(Context context, OnPick onPick) {
            this.context = context;
            this.onPick = onPick;
        }

        void setItems(List<String> values, boolean hot) {
            this.items.clear();
            this.items.addAll(values);
            this.hot = hot;
            notifyDataSetChanged();
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            LinearLayout linearLayout = new LinearLayout(this.context);
            linearLayout.setOrientation(1);
            LinearLayout row = new LinearLayout(this.context);
            row.setOrientation(0);
            row.setGravity(16);
            row.setPadding(NativeTheme.dp(this.context, 20.0f), 0, NativeTheme.dp(this.context, 20.0f), 0);
            linearLayout.addView(row, new LinearLayout.LayoutParams(-1, NativeTheme.dp(this.context, 54.0f)));
            TextView rank = new TextView(this.context);
            rank.setTextColor(NativeTheme.tertiary(this.context));
            rank.setTextSize(2, 14.0f);
            rank.setTypeface(NativeTheme.boldTypeface());
            rank.setGravity(17);
            LinearLayout.LayoutParams rankParams = new LinearLayout.LayoutParams(NativeTheme.dp(this.context, 22.0f), -2);
            row.addView(rank, rankParams);
            TextView word = new TextView(this.context);
            word.setTextColor(NativeTheme.foreground(this.context));
            word.setTextSize(2, 14.0f);
            word.setTypeface(NativeTheme.bodyTypeface());
            word.setSingleLine(true);
            word.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams wordParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
            wordParams.leftMargin = NativeTheme.dp(this.context, 12.0f);
            row.addView(word, wordParams);
            View line = new View(this.context);
            line.setBackgroundColor(NativeTheme.hairline(this.context));
            LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(this.context, 0.5f)));
            lineParams.leftMargin = NativeTheme.dp(this.context, 18.0f);
            lineParams.rightMargin = NativeTheme.dp(this.context, 18.0f);
            linearLayout.addView(line, lineParams);
            linearLayout.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            return new Holder(linearLayout, rank, word);
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public void onBindViewHolder(Holder holder, int position) {
            final String value = this.items.get(position);
            boolean showRank = this.hot;
            holder.rank.setVisibility(showRank ? 0 : 8);
            holder.rank.setText(showRank ? String.valueOf(position + 1) : "");
            holder.rank.setTextColor((!showRank || position >= 3) ? NativeTheme.tertiary(this.context) : NativeTheme.navBlue(this.context));
            holder.word.setText(value);
            holder.word.setTextColor(NativeTheme.foreground(this.context));
            holder.root.setOnClickListener(new View.OnClickListener() {
        final SuggestionAdapter f$0 = SuggestionAdapter.this; // from class: com.biibiagent.app.SearchView$SuggestionAdapter$$ExternalSyntheticLambda0
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    this.f$0.lambda$onBindViewHolder$0(value, view);
                }
            });
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$onBindViewHolder$0(String value, View v) {
            Haptics.tap(v);
            this.onPick.pick(value);
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public int getItemCount() {
            return this.items.size();
        }

        static final class Holder extends RecyclerView.ViewHolder {
            final TextView rank;
            final LinearLayout root;
            final TextView word;

            Holder(LinearLayout root, TextView rank, TextView word) {
                super(root);
                this.root = root;
                this.rank = rank;
                this.word = word;
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    static final class ResultRow extends LinearLayout {
        private final ImageView cover;
        private final TextView duration;
        private final TextView meta;
        private final TextView title;

        ResultRow(Context context) {
            super(context);
            setOrientation(0);
            setGravity(48);
            setPadding(NativeTheme.dp(context, 16.0f), NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 16.0f), NativeTheme.dp(context, 8.0f));
            setMinimumHeight(NativeTheme.dp(context, 92.0f));
            FrameLayout thumb = new FrameLayout(context);
            thumb.setBackground(NativeTheme.rounded(NativeTheme.mediaPlaceholder(context), NativeTheme.videoCornerRadius(context)));
            thumb.setClipToOutline(true);
            addView(thumb, new LinearLayout.LayoutParams(NativeTheme.dp(context, 128.0f), NativeTheme.dp(context, 76.0f)));
            this.cover = new ImageView(context);
            this.cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.addView(this.cover, new FrameLayout.LayoutParams(-1, -1));
            this.duration = new TextView(context);
            this.duration.setTextColor(-1);
            this.duration.setTextSize(2, 11.0f);
            this.duration.setTypeface(NativeTheme.numberTypeface());
            this.duration.setGravity(17);
            this.duration.setMinWidth(NativeTheme.dp(context, 38.0f));
            this.duration.setPadding(NativeTheme.dp(context, 4.0f), 0, NativeTheme.dp(context, 4.0f), 0);
            this.duration.setBackground(NativeTheme.rounded(-1811939328, NativeTheme.dp(context, 4.0f)));
            FrameLayout.LayoutParams durationParams = new FrameLayout.LayoutParams(-2, NativeTheme.dp(context, 17.0f));
            durationParams.gravity = 8388693;
            durationParams.rightMargin = NativeTheme.dp(context, 4.0f);
            durationParams.bottomMargin = NativeTheme.dp(context, 4.0f);
            thumb.addView(this.duration, durationParams);
            LinearLayout copy = new LinearLayout(context);
            copy.setOrientation(1);
            LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(0, NativeTheme.dp(context, 76.0f), 1.0f);
            copyParams.leftMargin = NativeTheme.dp(context, 12.0f);
            addView(copy, copyParams);
            this.title = new TextView(context);
            this.title.setTextColor(NativeTheme.foreground(context));
            this.title.setTextSize(2, 14.0f);
            this.title.setTypeface(NativeTheme.bodyTypeface());
            this.title.setMaxLines(2);
            this.title.setEllipsize(TextUtils.TruncateAt.END);
            NativeTheme.applyIosLineHeight(this.title, 17.0f);
            copy.addView(this.title, new LinearLayout.LayoutParams(-1, -2));
            View spacer = new View(context);
            copy.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1.0f));
            this.meta = new TextView(context);
            this.meta.setTextColor(NativeTheme.secondary(context));
            this.meta.setTextSize(2, 11.0f);
            this.meta.setTypeface(NativeTheme.bodyTypeface());
            this.meta.setSingleLine(true);
            this.meta.setEllipsize(TextUtils.TruncateAt.END);
            copy.addView(this.meta, new LinearLayout.LayoutParams(-1, -2));
        }

        void setItem(VideoItem item, final Runnable open) {
            this.title.setText(item.title);
            String play = (item.playText == null || item.playText.isEmpty()) ? NativeTheme.count(item.play) : item.playText;
            this.meta.setText((TextUtils.isEmpty(item.owner) ? "" : item.owner + " · ") + play + " 播放");
            this.duration.setText(item.duration);
            Glide.with(this).load(item.pic).centerCrop().into(this.cover);
            setOnClickListener(new View.OnClickListener() {
        final ResultRow f$0 = ResultRow.this; // from class: com.biibiagent.app.SearchView$ResultRow$$ExternalSyntheticLambda0
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    open.run();
                }
            });
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    static final class ResultHolder extends RecyclerView.ViewHolder {
        final VideoRowView row;

        ResultHolder(VideoRowView row) {
            super(row);
            this.row = row;
        }
    }
}
