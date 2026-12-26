package com.biibiagent.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Global bottom drawer for the main shell. The peek keeps four compact slots
 * (视频流 / 动态 / 收藏夹 / 当前第四个入口，默认设置); swiping up opens the
 * drawer with module shortcuts and conversation history.
 */
final class GlassTabBarView extends ChatDrawerOverlay {
    interface OnReselect {
        void reselect(String id);
    }

    interface OnSelect {
        void select(String id);
    }

    interface OnCycle {
        void cycle(int direction);
    }

    private static final class Slot {
        final LinearLayout item;
        final ImageView icon;
        final TextView label;
        String id = "";
        String title = "";
        int iconRes;
        int idx = -1;
        boolean selected;
        boolean dark;
        int iconColor;
        int labelColor;
        ValueAnimator colorAnimator;

        Slot(LinearLayout item, ImageView icon, TextView label) {
            this.item = item;
            this.icon = icon;
            this.label = label;
        }
    }

    private final Context context;
    private final String[] titles = {"视频流", "动态", "AI", "收藏夹", "稍后再看", "播放历史", "搜索", "消息", "私信", "通知", "设置"};
    private final String[] ids = {"recommend", "dynamic", "fish", "favorites", "watch_later", "history", "search", "messages", "messages_dm", "messages_notice", "settings"};
    private final int[] icons = {R.drawable.ic_nav_home, R.drawable.ic_nav_dynamic, R.drawable.ic_nav_ai,
        R.drawable.ic_nav_favorite, R.drawable.ic_nav_watch_later, R.drawable.ic_nav_history,
        R.drawable.ic_nav_search, R.drawable.ic_nav_messages, R.drawable.ic_nav_messages,
        R.drawable.ic_nav_notice, R.drawable.ic_nav_settings};
    private final Slot[] slots = new Slot[5];
    private final ArgbEvaluator argb = new ArgbEvaluator();

    private OnSelect onSelect;
    private OnReselect onReselect;
    private OnCycle onCycle;
    private Runnable onExpand;
    private String selectedId = "recommend";
    private boolean hidden;
    private boolean playerPeekActive;
    private FrameLayout row;
    private LinearLayout slotRow;
    private View pill;
    private GradientDrawable pillDrawable;
    private int pillSelectedIndex = -1;

    GlassTabBarView(Context context) {
        super(context);
        this.context = context;
        this.row = buildRow();
        setPeekView(this.row);
    }

    private int dp(float value) {
        return NativeTheme.dp(context, value);
    }

    private int indexOf(String id) {
        if (id == null) return -1;
        for (int i = 0; i < ids.length; i += 1) {
            if (ids[i].equals(id)) return i;
        }
        return -1;
    }

    private boolean isFixed(String id) {
        return "recommend".equals(id) || "dynamic".equals(id) || "favorites".equals(id) || "fish".equals(id);
    }

    private String[] compactIds() {
        return new String[]{"recommend", "dynamic", "favorites", "messages"};
    }

    private void rebuild() {
        rebuild(true);
    }

    private void rebuild(boolean animate) {
        String[] compact = compactIds();
        boolean same = row != null;
        for (int i = 0; i < compact.length && same; i += 1) {
            Slot s = slots[i];
            if (s == null) {
                same = false;
                break;
            }
            int idx = Math.max(0, indexOf(compact[i]));
            if (!s.id.equals(compact[i]) || s.iconRes != icons[idx]
                || !s.title.equals(titles[idx])) {
                same = false;
            }
        }
        if (!same) {
            FrameLayout next = buildRow();
            this.row = next;
            if (playerPeekActive) return;
            setPeekView(next, animate && getWidth() > 0);
            if (animate) postBounceSelected();
            return;
        }
        updateSlotStates(animate && !playerPeekActive);
    }

    private void positionPill(boolean animate) {
        if (this.row == null || this.pill == null || this.slotRow == null) return;
        String[] compact = compactIds();
        int targetIndex = -1;
        for (int i = 0; i < compact.length && i < slots.length; i += 1) {
            if (compact[i].equals(selectedId)) {
                targetIndex = i;
                break;
            }
        }
        if (targetIndex < 0) targetIndex = 0;
        Slot s = slots[targetIndex];
        if (s == null || s.item.getWidth() <= 0 || s.item.getHeight() <= 0) {
            if (animate) {
                this.row.post(new Runnable() {
                    @Override
                    public void run() {
                        positionPill(false);
                    }
                });
            }
            return;
        }
        float targetX = this.slotRow.getLeft() + s.item.getLeft();
        float targetY = this.slotRow.getTop() + s.item.getTop();
        FrameLayout.LayoutParams lp = this.pill.getLayoutParams() instanceof FrameLayout.LayoutParams
            ? (FrameLayout.LayoutParams) this.pill.getLayoutParams()
            : new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.START);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = 0;
        int targetLpW = s.item.getWidth();
        int targetLpH = s.item.getHeight();
        int targetLpTop = Math.round(targetY);
        if (lp.width != targetLpW || lp.height != targetLpH || lp.topMargin != targetLpTop) {
            lp.width = targetLpW;
            lp.height = targetLpH;
            lp.topMargin = targetLpTop;
            this.pill.setLayoutParams(lp);
        }
        boolean changedSelection = this.pillSelectedIndex != targetIndex;
        if (!animate || !changedSelection || this.pillSelectedIndex < 0) {
            this.pill.animate().cancel();
            this.pill.setTranslationX(targetX);
        } else {
            this.pill.animate().cancel();
            this.pill.animate().translationX(targetX)
                .setDuration(260L).setInterpolator(DrawerMotion.easeOut()).start();
        }
        this.pillSelectedIndex = targetIndex;
    }

    private void postBounceSelected() {
        post(new Runnable() {
            @Override
            public void run() {
                if (playerPeekActive) return;
                for (int i = 0; i < slots.length; i += 1) {
                    Slot s = slots[i];
                    if (s == null || !s.selected) continue;
                    s.icon.animate().cancel();
                    s.icon.setScaleX(0.84f);
                    s.icon.setScaleY(0.84f);
                    s.icon.animate().scaleX(1.1f).scaleY(1.1f).setDuration(280L)
                        .setInterpolator(new OvershootInterpolator(2.2f)).start();
                }
            }
        });
    }

    private int blend(int from, int to, float t) {
        Integer value = (Integer) argb.evaluate(t, from, to);
        return value == null ? to : value;
    }

    private void applySlotColors(Slot s, int icon, int label) {
        s.iconColor = icon;
        s.labelColor = label;
        s.icon.setColorFilter(icon);
        s.label.setTextColor(label);
    }

    private void updateSlotStates(boolean animate) {
        String[] compact = compactIds();
        boolean dark = isDark();
        for (int i = 0; i < compact.length; i += 1) {
            Slot s = slots[i];
            if (s == null) continue;
            String id = compact[i];
            boolean on = id.equals(selectedId);
            boolean becameSelected = on && !s.selected;
            boolean selectionChanged = on != s.selected;
            boolean themeChanged = s.dark != dark;
            int iconTarget = on ? NativeTheme.tabSelected(context) : NativeTheme.tabUnselected(context, dark);
            int labelTarget = iconTarget;
            s.selected = on;
            s.dark = dark;
            s.label.setTypeface(on ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
            s.item.setSelected(on);
            if (!selectionChanged && !themeChanged) continue;

            if (s.colorAnimator != null) {
                s.colorAnimator.cancel();
                s.colorAnimator = null;
            }
            if (!animate) {
                applySlotColors(s, iconTarget, labelTarget);
                s.icon.animate().cancel();
                s.icon.setScaleX(on ? 1.1f : 1f);
                s.icon.setScaleY(on ? 1.1f : 1f);
                continue;
            }
            final int fromIcon = s.iconColor;
            final int fromLabel = s.labelColor;
            ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(220L);
            animator.setInterpolator(new DecelerateInterpolator(1.6f));
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    float t = ((Float) animation.getAnimatedValue()).floatValue();
                    applySlotColors(s,
                        blend(fromIcon, iconTarget, t),
                        blend(fromLabel, labelTarget, t));
                }
            });
            animator.addListener(new AnimatorListenerAdapter() {
                private boolean cancelled;

                @Override
                public void onAnimationStart(Animator animation) {
                    s.colorAnimator = (ValueAnimator) animation;
                }

                @Override
                public void onAnimationCancel(Animator animation) {
                    cancelled = true;
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    if (s.colorAnimator == animation) s.colorAnimator = null;
                    if (!cancelled) applySlotColors(s, iconTarget, labelTarget);
                }
            });
            s.colorAnimator = animator;
            animator.start();
            s.icon.animate().cancel();
            if (on || becameSelected) {
                s.icon.setScaleX(0.84f);
                s.icon.setScaleY(0.84f);
                s.icon.animate().scaleX(1.1f).scaleY(1.1f).setDuration(280L)
                    .setInterpolator(new OvershootInterpolator(2.2f)).start();
            } else {
                s.icon.animate().scaleX(1f).scaleY(1f).setDuration(180L)
                    .setInterpolator(new DecelerateInterpolator(1.5f)).start();
            }
        }
        if (this.pillDrawable != null) {
            this.pillDrawable.setColor(NativeTheme.tabPill(context, dark));
        }
        positionPill(animate && !playerPeekActive);
    }

    private FrameLayout buildRow() {
        FrameLayout wrap = new FrameLayout(context);
        this.slotRow = new LinearLayout(context);
        this.slotRow.setOrientation(LinearLayout.HORIZONTAL);
        this.slotRow.setGravity(Gravity.CENTER_VERTICAL);
        this.slotRow.setPadding(dp(6), dp(4), dp(6), dp(10));
        this.slotRow.setMinimumHeight(dp(76));
        this.pill = new View(context);
        this.pillDrawable = new GradientDrawable();
        this.pillDrawable.setCornerRadius(dp(10));
        this.pillDrawable.setColor(NativeTheme.tabPill(context, isDark()));
        this.pill.setBackground(this.pillDrawable);
        wrap.addView(this.pill, new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.START));
        this.pillSelectedIndex = -1;
        String[] compact = compactIds();
        boolean dark = isDark();
        for (int i = compact.length; i < slots.length; i += 1) {
            slots[i] = null;
        }
        for (int slotIndex = 0; slotIndex < compact.length; slotIndex += 1) {
            final String id = compact[slotIndex];
            final int idx = Math.max(0, indexOf(id));
            boolean on = id.equals(selectedId);
            final LinearLayout item = new LinearLayout(context);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(4), dp(5), dp(4), dp(5));
            item.setClickable(true);
            item.setFocusable(true);
            item.setContentDescription(titles[idx]);
            item.setBackground(null);
            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(0, dp(62), 1f);
            itemLp.leftMargin = dp(3);
            itemLp.rightMargin = dp(3);

            ImageView icon = new ImageView(context);
            icon.setImageResource(icons[idx]);
            int iconColor = on ? NativeTheme.tabSelected(context) : NativeTheme.tabUnselected(context, dark);
            icon.setColorFilter(iconColor);
            icon.setScaleX(on ? 1.1f : 1f);
            icon.setScaleY(on ? 1.1f : 1f);
            item.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));

            TextView label = new TextView(context);
            label.setText(titles[idx]);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
            label.setTypeface(on ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
            label.setIncludeFontPadding(false);
            label.setSingleLine(true);
            label.setTextColor(iconColor);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(-2, -2);
            labelLp.topMargin = dp(4);
            item.addView(label, labelLp);

            final Slot state = new Slot(item, icon, label);
            state.id = id;
            state.title = titles[idx];
            state.iconRes = icons[idx];
            state.idx = idx;
            state.selected = on;
            state.dark = dark;
            state.iconColor = iconColor;
            state.labelColor = iconColor;
            slots[slotIndex] = state;

            item.setSelected(on);
            item.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    Haptics.tap(v);
                    String clickId = state.id;
                    if (clickId == null || clickId.isEmpty()) return;
                    if (clickId.equals(selectedId)) {
                        if (onReselect != null) onReselect.reselect(clickId);
                        return;
                    }
                    if ("fish".equals(clickId)) {
                        // AI has no separate page: the same bottom drawer lists all
                        // conversations, so keep the current tab highlighted.
                        if (onSelect != null) onSelect.select("fish");
                        return;
                    }
                    selectedId = clickId;
                    rebuild();
                    if (onSelect != null) onSelect.select(clickId);
                }
            });
            this.slotRow.addView(item, itemLp);
        }
        wrap.addView(this.slotRow, new FrameLayout.LayoutParams(-1, -2));
        this.slotRow.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)) {
                    positionPill(false);
                }
            }
        });
        wrap.post(new Runnable() {
            @Override
            public void run() {
                positionPill(false);
            }
        });
        return wrap;
    }

    void setOnSelect(OnSelect value) {
        this.onSelect = value;
    }

    void setOnReselect(OnReselect value) {
        this.onReselect = value;
    }

    void setOnCycle(OnCycle value) {
        this.onCycle = value;
    }

    void setOnExpand(Runnable value) {
        this.onExpand = value;
    }

    void setBackdropSource(View view) {
        setDrawerBackdropSource(view);
    }

    void setForcedDark(boolean value) {
        if (isForcedDark() == value) return;
        setDrawerForcedDark(value);
        rebuild(false);
    }

    void setFourth(String title, int iconRes, String id) {
        int idx = indexOf(id);
        boolean changed = false;
        if (idx >= 0) {
            if (title != null && !title.trim().isEmpty() && !titles[idx].equals(title.trim())) {
                titles[idx] = title.trim();
                changed = true;
            }
            if (iconRes != 0 && icons[idx] != iconRes) {
                icons[idx] = iconRes;
                changed = true;
            }
        }
        if (id != null && !id.isEmpty()) {
            if (!id.equals(selectedId)) changed = true;
            selectedId = id;
        }
        if (changed) rebuild();
    }

    void selectId(String id, boolean notify) {
        if (id == null || id.isEmpty()) return;
        int index = indexOf(id);
        if (index < 0) return;
        if ("search".equals(id)) {
            if (notify && onSelect != null) onSelect.select(id);
            return;
        }
        boolean changed = !id.equals(selectedId);
        selectedId = id;
        if (changed) rebuild();
        if (notify && onSelect != null) onSelect.select(id);
    }

    /** Restore the regular home drawer tabs after leaving the Messages page. */
    void leaveMessagesPage(String homeSelectedId) {
        boolean changed = false;
        if (homeSelectedId != null && indexOf(homeSelectedId) >= 0 && !homeSelectedId.equals(this.selectedId)) {
            this.selectedId = homeSelectedId;
            changed = true;
        }
        if (changed) rebuild();
    }

    @Override
    protected int peekUpTargetMode() {
        if (!this.playerPeekActive && hasFavoritesSource() && "favorites".equals(this.selectedId)) {
            return MODE_FAVORITES;
        }
        return super.peekUpTargetMode();
    }

    void previewExpansion(float value) {
        if (value <= 0.01f) {
            if (isPeekDragPreviewActive()) cancelPeekDragPreview();
            else if (isExpanded()) closeDrawer();
        } else if (!isExpanded() && getMode() == MODE_COLLAPSED) {
            previewPeekDrag(value);
        }
    }

    void collapse() {
        closeDrawer();
    }

    void setExpanded(boolean expanded, boolean animate) {
        if (expanded) {
            if (isPeekDragPreviewActive()) {
                openPeekDragPreview();
                return;
            }
            if (getMode() != MODE_HISTORY && getMode() != MODE_CHAT && getMode() != MODE_VIDEO
                && getMode() != MODE_FAVORITES) {
                openHistory();
            }
        } else {
            if (isPeekDragPreviewActive()) cancelPeekDragPreview();
            if (isExpanded()) closeDrawer();
        }
    }

    void setHidden(boolean shouldHide, boolean animate) {
        if (shouldHide) {
            if (isExpanded()) closeDrawer();
            setPeekAllowed(false, animate);
            if (!this.hidden) {
                this.hidden = true;
                if (animate) animate().alpha(0f).setDuration(140L).withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (hidden) setVisibility(GONE);
                    }
                }).start();
                else setVisibility(GONE);
            }
        } else {
            boolean wasHidden = this.hidden;
            if (this.hidden) {
                this.hidden = false;
                if (!isPipHidden()) setVisibility(VISIBLE);
                animate().cancel();
                setAlpha(animate ? 0f : 1f);
                if (animate) animate().alpha(1f).setDuration(160L).start();
            }
            if (wasHidden) setPeekAllowed(true, animate);
        }
    }

    @Override
    boolean pipCanRestoreVisibility() {
        return !this.hidden;
    }

    /** Cross-fade the persistent drawer peek from the home tabs to the player dock. */
    void attachPlayerPeek(View playerPeek) {
        this.playerPeekActive = true;
        if (this.hidden) {
            this.hidden = false;
            animate().cancel();
            if (!isPipHidden()) setVisibility(VISIBLE);
            setAlpha(1f);
        }
        prepareHomePeekRestore();
        setPeekView(playerPeek, true);
        if (getMode() == MODE_HIDDEN) syncPeekAfterViewSwap(true);
    }

    /** Cross-fade back to the home tabs without closing/reopening the drawer. */
    void detachPlayerPeek() {
        this.playerPeekActive = false;
        prepareHomePeekRestore();
        if (isExpanded()) setMode(MODE_COLLAPSED, false);
        if (getMode() == MODE_HIDDEN) {
            setPeekView(this.row, false);
            syncPeekAfterViewSwap(true);
        } else {
            syncPeekAfterViewSwap(true);
            setPeekView(this.row, true);
            postBounceSelected();
        }
    }

    @Override
    void onHistoryShortcutSelected(String id) {
        if (onSelect != null) onSelect.select(id);
    }

    View peekAnchor() {
        return getDrawerAnchor();
    }
}
