package com.biibiagent.app;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;

/* JADX INFO: loaded from: classes3.dex */
final class DanmakuSettingsDialog {
    private DanmakuSettingsDialog() {
    }

    static void show(final Context context) {
        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(1);
        int side = NativeTheme.dp(context, 20.0f);
        linearLayout.setPadding(side, NativeTheme.dp(context, 4.0f), side, NativeTheme.dp(context, 4.0f));
        LinearLayout toggleRow = new LinearLayout(context);
        toggleRow.setOrientation(0);
        toggleRow.setGravity(16);
        toggleRow.setMinimumHeight(NativeTheme.dp(context, 52.0f));
        TextView toggleTitle = new TextView(context);
        toggleTitle.setText("弹幕显示");
        toggleTitle.setTextSize(2, 13.0f);
        toggleTitle.setTextColor(NativeTheme.foreground(context));
        toggleTitle.setTypeface(NativeTheme.titleTypeface());
        toggleRow.addView(toggleTitle, new LinearLayout.LayoutParams(0, -2, 1.0f));
        final SettingsToggle toggle = new SettingsToggle(context);
        toggle.setChecked(DanmakuSettings.enabled(context));
        toggle.setOnCheckedChangeListener(new SettingsToggle.OnCheckedChangeListener() {
            @Override // com.biibiagent.app.SettingsToggle.OnCheckedChangeListener
            public final void onCheckedChanged(SettingsToggle settingsToggle, boolean z) {
                DanmakuSettings.setEnabled(context, z);
            }
        });
        toggleRow.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                toggle.toggle();
            }
        });
        FrameLayout toggleHost = new FrameLayout(context);
        toggleHost.addView(toggle, new FrameLayout.LayoutParams(NativeTheme.dp(context, 72.0f), NativeTheme.dp(context, 52.0f), 8388627));
        toggleRow.addView(toggleHost, new LinearLayout.LayoutParams(NativeTheme.dp(context, 72.0f), -1));
        linearLayout.addView(toggleRow, new LinearLayout.LayoutParams(-1, NativeTheme.dp(context, 52.0f)));
        addWeightRow(linearLayout, context);
        addSlider(linearLayout, context, "不透明度", 0.0f, 100.0f, 1.0f, DanmakuSettings.opacity(context), new Function() {
            @Override // java.util.function.Function
            public final Object apply(Object obj) {
                return DanmakuSettingsDialog.lambda$show$2((Float) obj);
            }
        }, new Consumer() {
            @Override // java.util.function.Consumer
            public final void accept(Object obj) {
                DanmakuSettings.setOpacity(context, ((Float) obj).floatValue());
            }
        });
        addSlider(linearLayout, context, "字号", 50.0f, 150.0f, 1.0f, DanmakuSettings.size(context), new Function() {
            @Override // java.util.function.Function
            public final Object apply(Object obj) {
                return DanmakuSettingsDialog.lambda$show$4((Float) obj);
            }
        }, new Consumer() {
            @Override // java.util.function.Consumer
            public final void accept(Object obj) {
                DanmakuSettings.setSize(context, ((Float) obj).floatValue());
            }
        });
        addSlider(linearLayout, context, "速度", 50.0f, 200.0f, 1.0f, DanmakuSettings.speed(context), new Function() {
            @Override // java.util.function.Function
            public final Object apply(Object obj) {
                return String.format(Locale.CHINA, "%.1f×", Float.valueOf(((Float) obj).floatValue() / 100.0f));
            }
        }, new Consumer() {
            @Override // java.util.function.Consumer
            public final void accept(Object obj) {
                DanmakuSettings.setSpeed(context, ((Float) obj).floatValue());
            }
        });
        addSlider(linearLayout, context, "显示区域", 5.0f, 100.0f, 5.0f, DanmakuSettings.area(context), new Function() {
            @Override // java.util.function.Function
            public final Object apply(Object obj) {
                return DanmakuSettingsDialog.lambda$show$8((Float) obj);
            }
        }, new Consumer() {
            @Override // java.util.function.Consumer
            public final void accept(Object obj) {
                DanmakuSettings.setArea(context, ((Float) obj).floatValue());
            }
        });
        new AlertDialog.Builder(context).setTitle("弹幕").setView(linearLayout).setPositiveButton("完成", (DialogInterface.OnClickListener) null).show();
    }

    static /* synthetic */ String lambda$show$2(Float value) {
        return Math.round(value.floatValue()) + "%";
    }

    private static void addWeightRow(LinearLayout parent, final Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(16);
        row.setMinimumHeight(NativeTheme.dp(context, 48.0f));
        TextView title = new TextView(context);
        title.setText("字体粗细");
        title.setTextSize(2, 13.0f);
        title.setTextColor(NativeTheme.foreground(context));
        title.setTypeface(NativeTheme.titleTypeface());
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1.0f));

        final TextView[] chips = new TextView[DanmakuSettings.WEIGHT_LABELS.length];
        LinearLayout options = new LinearLayout(context);
        options.setOrientation(LinearLayout.HORIZONTAL);
        options.setGravity(16);
        for (int i = 0; i < chips.length; i += 1) {
            final int weight = i;
            TextView chip = new TextView(context);
            chip.setText(DanmakuSettings.WEIGHT_LABELS[i]);
            chip.setTextSize(2, 12.0f);
            chip.setGravity(17);
            chip.setSingleLine(true);
            chip.setIncludeFontPadding(false);
            chip.setPadding(NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 6.0f),
                NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 6.0f));
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                    Haptics.tap(view);
                    DanmakuSettings.setWeight(context, weight);
                    refreshWeightChips(context, chips);
                }
            });
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) chipParams.leftMargin = NativeTheme.dp(context, 6.0f);
            options.addView(chip, chipParams);
            chips[i] = chip;
        }
        refreshWeightChips(context, chips);
        row.addView(options, new LinearLayout.LayoutParams(-2, -2));
        parent.addView(row, new LinearLayout.LayoutParams(-1, NativeTheme.dp(context, 48.0f)));
    }

    private static void refreshWeightChips(Context context, TextView[] chips) {
        int selected = DanmakuSettings.weight(context);
        for (int i = 0; i < chips.length; i += 1) {
            boolean active = i == selected;
            chips[i].setTextColor(active ? NativeTheme.TAB_PINK : NativeTheme.secondary(context));
            chips[i].setTypeface(active ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
            if (active) {
                GradientDrawable bg = NativeTheme.rounded(NativeTheme.tabPill(context), NativeTheme.dp(context, 14.0f));
                bg.setStroke(Math.max(1, NativeTheme.dp(context, 0.7f)), NativeTheme.tabPillStroke(context));
                chips[i].setBackground(bg);
            } else {
                chips[i].setBackground(null);
            }
        }
    }

    static /* synthetic */ String lambda$show$4(Float value) {
        return Math.round(value.floatValue()) + "%";
    }

    static /* synthetic */ String lambda$show$8(Float value) {
        return Math.round(value.floatValue()) + "%";
    }

    private static void addSlider(LinearLayout parent, Context context, String title, final float min, final float max, final float step, float current, final Function<Float, String> format, final Consumer<Float> setter) {
        final SettingsBarSlider bar = new SettingsBarSlider(context);
        bar.configure(title, format.apply(Float.valueOf(current)), (current - min) / (max - min));
        bar.setOnValueChangedListener(new SettingsBarSlider.OnValueChanged() {
            @Override // com.biibiagent.app.SettingsBarSlider.OnValueChanged
            public final void onChanged(float f) {
                DanmakuSettingsDialog.lambda$addSlider$10(min, max, step, bar, format, setter, f);
            }
        });
        parent.addView(bar, new LinearLayout.LayoutParams(-1, NativeTheme.dp(context, 52.0f)));
    }

    static /* synthetic */ void lambda$addSlider$10(float min, float max, float step, SettingsBarSlider bar, Function format, Consumer setter, float value) {
        float raw = ((max - min) * value) + min;
        if (step > 0.0f) {
            raw = Math.round(raw / step) * step;
        }
        float raw2 = Math.max(min, Math.min(max, raw));
        bar.setValueText((String) format.apply(Float.valueOf(raw2)));
        setter.accept(Float.valueOf(raw2));
    }
}
