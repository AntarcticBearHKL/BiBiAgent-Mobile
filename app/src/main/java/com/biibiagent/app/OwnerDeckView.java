package com.biibiagent.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/* JADX INFO: loaded from: classes3.dex */
final class OwnerDeckView extends FrameLayout implements FollowStore.Listener {
    private final List<OwnerCard> cards;
    private int currentIndex;
    private float downX;
    private float downY;
    private boolean dragging;
    private float flipValue;
    private Listener listener;
    private boolean moved;
    private final List<VideoOwner> owners;
    private List<VideoOwner> pendingOwners;
    private boolean returning;
    private final Paint ringPaint;
    private final RectF ringRect;
    private final Paint ringTrack;
    private final int singleCardHeight;
    private final int singleDeckHeight;
    private ValueAnimator snapAnimator;
    private int snapToken;
    private boolean snapping;
    private final List<Integer> stack;
    private final int stackedCardHeight;
    private final int stackedDeckHeight;
    private final int touchSlop;

    /* JADX INFO: Access modifiers changed from: private */
    interface FollowAction {
        void run(boolean z);
    }

    interface Listener {
        void onFollow(VideoOwner videoOwner, boolean z);

        void onOpenProfile(long j);
    }

    OwnerDeckView(Context context) {
        super(context);
        this.cards = new ArrayList();
        this.owners = new ArrayList();
        this.stack = new ArrayList();
        this.ringPaint = new Paint(1);
        this.ringTrack = new Paint(1);
        this.ringRect = new RectF();
        this.currentIndex = 0;
        this.flipValue = 0.0f;
        this.snapping = false;
        this.returning = false;
        this.dragging = false;
        this.moved = false;
        this.downX = 0.0f;
        this.downY = 0.0f;
        this.snapToken = 0;
        setClipChildren(false);
        setClipToPadding(false);
        setBackgroundColor(0);
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        this.singleDeckHeight = NativeTheme.dp(context, 108.0f);
        this.stackedDeckHeight = NativeTheme.dp(context, 180.0f);
        this.singleCardHeight = NativeTheme.dp(context, 108.0f);
        this.stackedCardHeight = NativeTheme.dp(context, 138.0f);
        setLayoutParams(new LinearLayout.LayoutParams(-1, this.singleDeckHeight));
        FollowStore.addListener(this);
        this.ringPaint.setStyle(Paint.Style.STROKE);
        this.ringTrack.setStyle(Paint.Style.STROKE);
        this.ringTrack.setColor(NativeTheme.hairline(context));
        this.ringPaint.setStrokeWidth(NativeTheme.dp(context, 2.0f));
        this.ringTrack.setStrokeWidth(NativeTheme.dp(context, 1.0f));
    }

    void setListener(Listener value) {
        this.listener = value;
    }

    boolean isStacked() {
        return this.cards.size() > 1;
    }

    private int deckHeight() {
        return this.cards.size() > 1 ? this.stackedDeckHeight : this.singleDeckHeight;
    }

    private int cardHeight() {
        return this.cards.size() > 1 ? this.stackedCardHeight : this.singleCardHeight;
    }

    private void updateHeight() {
        int height = deckHeight();
        ViewGroup.LayoutParams params = getLayoutParams();
        if (params != null && params.height != height) {
            params.height = height;
            setLayoutParams(params);
        }
        int ch = cardHeight();
        for (OwnerCard card : this.cards) {
            ViewGroup.LayoutParams lp = card.getLayoutParams();
            if (lp != null && lp.height != ch) {
                lp.height = ch;
                card.setLayoutParams(lp);
            }
        }
        requestLayout();
    }

    void setOwners(List<VideoOwner> values) {
        if (this.dragging || this.snapping || this.returning) {
            this.pendingOwners = copyOwners(values);
            return;
        }
        this.pendingOwners = null;
        stopSnap();
        List<VideoOwner> merged = copyOwners(values);
        long previousMid = this.currentIndex < this.owners.size() ? this.owners.get(this.currentIndex).mid : 0L;
        boolean sameMids = merged.size() == this.owners.size();
        if (sameMids) {
            for (int i = 0; i < merged.size(); i++) {
                if (merged.get(i).mid != this.owners.get(i).mid) {
                    sameMids = false;
                    break;
                }
            }
        }
        this.owners.clear();
        this.owners.addAll(merged);
        if (sameMids && this.cards.size() == this.owners.size()) {
            for (int i2 = 0; i2 < this.owners.size(); i2++) {
                this.cards.get(i2).update(this.owners.get(i2));
            }
            removeAllViews();
            int height = cardHeight();
            for (OwnerCard card : this.cards) {
                addView(card, new FrameLayout.LayoutParams(-1, height));
            }
            normalizeStack(previousMid);
            updateHeight();
            applyTransforms();
            return;
        }
        if (this.owners.isEmpty()) {
            removeAllViews();
            this.cards.clear();
            normalizeStack(0L);
            updateHeight();
            requestLayout();
            return;
        }
        Map<Long, OwnerCard> existing = new HashMap<>();
        for (OwnerCard card : this.cards) {
            if (card != null && !existing.containsKey(Long.valueOf(card.owner.mid))) {
                existing.put(Long.valueOf(card.owner.mid), card);
            }
        }
        List<OwnerCard> nextCards = new ArrayList<>();
        for (int i3 = 0; i3 < this.owners.size(); i3++) {
            VideoOwner owner = this.owners.get(i3);
            OwnerCard card = existing.remove(Long.valueOf(owner.mid));
            if (card == null) {
                card = new OwnerCard(getContext(), owner);
            } else {
                card.update(owner);
            }
            final int index = i3;
            card.onFollow = new FollowAction() {
        final OwnerDeckView f$0 = OwnerDeckView.this; // from class: com.biibiagent.app.OwnerDeckView$$ExternalSyntheticLambda2
                @Override // com.biibiagent.app.OwnerDeckView.FollowAction
                public final void run(boolean z) {
                    this.f$0.lambda$setOwners$0(index, z);
                }
            };
            nextCards.add(card);
        }
        removeAllViews();
        this.cards.clear();
        int height = cardHeight();
        for (OwnerCard card2 : nextCards) {
            addView(card2, new FrameLayout.LayoutParams(-1, height));
            this.cards.add(card2);
        }
        normalizeStack(previousMid);
        this.flipValue = 0.0f;
        Iterator<OwnerCard> it = this.cards.iterator();
        while (it.hasNext()) {
            applyFollowState(it.next());
        }
        updateHeight();
        requestLayout();
        applyTransforms();
    }

    private List<VideoOwner> copyOwners(List<VideoOwner> values) {
        List<VideoOwner> merged = new ArrayList<>();
        if (values == null) {
            return merged;
        }
        for (VideoOwner incoming : values) {
            if (incoming == null || incoming.mid <= 0) {
                continue;
            }
            VideoOwner copy = new VideoOwner();
            copy.mid = incoming.mid;
            copy.name = incoming.name == null ? "" : incoming.name;
            copy.face = incoming.face == null ? "" : incoming.face;
            copy.role = incoming.role == null ? "" : incoming.role;
            copy.follower = incoming.follower;
            VideoOwner duplicate = null;
            for (VideoOwner item : merged) {
                if (item.mid == copy.mid) {
                    duplicate = item;
                    break;
                }
            }
            if (duplicate != null) {
                if (duplicate.name.isEmpty()) {
                    duplicate.name = copy.name;
                }
                if (duplicate.face.isEmpty()) {
                    duplicate.face = copy.face;
                }
                if (duplicate.follower == 0) {
                    duplicate.follower = copy.follower;
                }
                if (!copy.role.isEmpty()) {
                    duplicate.role = copy.role;
                }
                continue;
            }
            for (VideoOwner old : this.owners) {
                if (old.mid == copy.mid) {
                    if (copy.name.isEmpty()) {
                        copy.name = old.name;
                    }
                    if (copy.face.isEmpty()) {
                        copy.face = old.face;
                    }
                    if (copy.follower == 0) {
                        copy.follower = old.follower;
                    }
                    if (copy.role.isEmpty()) {
                        copy.role = old.role;
                    }
                    break;
                }
            }
            merged.add(copy);
        }
        return merged;
    }

    private void flushPendingOwners() {
        if (this.pendingOwners == null || this.dragging || this.snapping || this.returning) {
            return;
        }
        List<VideoOwner> values = this.pendingOwners;
        this.pendingOwners = null;
        setOwners(values);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$setOwners$0(int index, boolean next) {
        if (index < this.owners.size() && this.listener != null) {
            this.listener.onFollow(this.owners.get(index), next);
        }
    }

    private void normalizeStack(long preferredMid) {
        this.stack.clear();
        if (this.owners.isEmpty()) {
            this.currentIndex = 0;
            return;
        }
        int preferred = -1;
        for (int i = 0; i < this.owners.size(); i++) {
            if (this.owners.get(i).mid == preferredMid) {
                preferred = i;
                break;
            }
        }
        if (preferred >= 0) {
            this.stack.add(Integer.valueOf(preferred));
        }
        for (int i2 = 0; i2 < this.owners.size(); i2++) {
            if (!this.stack.contains(Integer.valueOf(i2))) {
                this.stack.add(Integer.valueOf(i2));
            }
        }
        if (this.stack.size() != this.cards.size()) {
            this.stack.clear();
            for (int i3 = 0; i3 < this.cards.size(); i3++) {
                this.stack.add(Integer.valueOf(i3));
            }
        }
        if (this.stack.isEmpty()) {
            this.currentIndex = 0;
            return;
        }
        this.currentIndex = this.stack.get(0).intValue();
    }

    void updateOwner(VideoOwner owner) {
        if (owner == null) {
            return;
        }
        for (int i = 0; i < this.owners.size(); i++) {
            if (this.owners.get(i).mid == owner.mid) {
                VideoOwner merged = this.owners.get(i);
                if (!owner.name.isEmpty()) {
                    merged.name = owner.name;
                }
                if (!owner.face.isEmpty()) {
                    merged.face = owner.face;
                }
                if (owner.follower > 0) {
                    merged.follower = owner.follower;
                }
                if (!owner.role.isEmpty()) {
                    merged.role = owner.role;
                }
                this.cards.get(i).update(merged);
                return;
            }
        }
    }

    void setFollowState(long mid, boolean followed) {
        for (OwnerCard card : this.cards) {
            if (card.owner.mid == mid) {
                card.setFollowing(followed);
            }
        }
    }

    void setFollowBusy(long mid, boolean busy) {
        for (OwnerCard card : this.cards) {
            if (card.owner.mid == mid) {
                card.setBusy(busy);
            }
        }
    }

    private void applyFollowState(OwnerCard card) {
        Boolean cached = FollowStore.cached(card.owner.mid);
        if (cached != null) {
            card.setFollowing(cached.booleanValue());
        }
    }

    @Override // com.biibiagent.app.FollowStore.Listener
    public void onFollowChanged(long mid, boolean followed) {
        setFollowState(mid, followed);
    }

    void destroy() {
        stopSnap();
        FollowStore.removeListener(this);
    }

    @Override // android.widget.FrameLayout, android.view.View
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = View.MeasureSpec.getSize(widthSpec);
        super.onMeasure(View.MeasureSpec.makeMeasureSpec(width, 1073741824), View.MeasureSpec.makeMeasureSpec(deckHeight(), 1073741824));
    }

    @Override // android.widget.FrameLayout, android.view.ViewGroup, android.view.View
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int width = r - l;
        int ch = cardHeight();
        int top = ((b - t) - ch) / 2;
        for (OwnerCard card : this.cards) {
            card.layout(0, top, width, top + ch);
        }
        if (this.snapping || this.returning) {
            return;
        }
        applyTransforms();
    }

    private List<Integer> rotatedOrder() {
        List<Integer> result = new ArrayList<>(this.stack.size());
        if (this.stack.size() > 1) {
            for (int i = 1; i < this.stack.size(); i++) {
                result.add(this.stack.get(i));
            }
            result.add(this.stack.get(0));
        } else {
            result.addAll(this.stack);
        }
        return result;
    }

    private float[] restPose(int position, int cardIndex) {
        if (this.cards.size() <= 1) {
            return new float[]{0.0f, 0.0f, 0.0f, 1.0f};
        }
        switch (position) {
            case 0:
                // The front/top card always rests straight; only cards behind it fan out.
                return new float[]{0.0f, 0.0f, 0.0f, 1.0f};
            case 1:
                return new float[]{NativeTheme.dp(getContext(), 10.0f), NativeTheme.dp(getContext(), 8.0f), 3.15f, 0.97f};
            default:
                return new float[]{NativeTheme.dp(getContext(), -12.0f), NativeTheme.dp(getContext(), 16.0f), -3.7f, 0.945f};
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void applyTransforms() {
        float x;
        boolean z;
        float z2;
        float y;
        float rotation;
        float scale;
        int count = this.cards.size();
        if (count == 0) {
            return;
        }
        int i = 0;
        if (count == 1) {
            OwnerCard card = this.cards.get(0);
            card.setTranslationX(0.0f);
            card.setTranslationY(0.0f);
            card.setScaleX(1.0f);
            card.setScaleY(1.0f);
            card.setRotation(0.0f);
            card.setRotationY(0.0f);
            card.setAlpha(1.0f);
            card.setTranslationZ(0.0f);
            card.setClickable(!this.snapping);
            return;
        }
        if (this.stack.size() != count) {
            normalizeStack(this.currentIndex < this.owners.size() ? this.owners.get(this.currentIndex).mid : 0L);
        }
        if (this.stack.isEmpty()) {
            return;
        }
        int width = Math.max(1, getWidth());
        float distance = Math.max(NativeTheme.dp(getContext(), 90.0f), width * 0.3f);
        float p = Math.max(0.0f, Math.min(1.0f, Math.abs(this.flipValue)));
        float eased = p * p * (3.0f - (2.0f * p));
        int top = this.stack.get(0).intValue();
        int i2 = 0;
        while (i2 < count) {
            OwnerCard card2 = this.cards.get(i2);
            int position = this.stack.indexOf(Integer.valueOf(i2));
            if (position < 0) {
                position = count - 1;
            }
            if (i2 == top) {
                x = this.flipValue * distance;
                y = (-eased) * NativeTheme.dp(getContext(), 4.0f);
                rotation = restPose(i, i2)[2] + (this.flipValue * 3.15f);
                scale = (0.012f * eased) + 1.0f;
                z2 = p > 0.001f ? NativeTheme.dp(getContext(), 30.0f) : 0.0f;
                z = true;
            } else {
                int toPosition = Math.max(0, position - 1);
                float[] from = restPose(position, i2);
                float[] to = restPose(toPosition, i2);
                x = from[0] + ((to[0] - from[0]) * eased);
                z = true;
                float y2 = from[1] + ((to[1] - from[1]) * eased);
                float rotation2 = from[2] + ((to[2] - from[2]) * eased);
                float scale2 = from[3] + ((to[3] - from[3]) * eased);
                z2 = -NativeTheme.dp(getContext(), Math.min(2, position));
                y = y2;
                rotation = rotation2;
                scale = scale2;
            }
            card2.setTranslationX(x);
            card2.setTranslationY(y);
            card2.setScaleX(scale);
            card2.setScaleY(scale);
            card2.setRotation(rotation);
            card2.setRotationY(0.0f);
            card2.setAlpha(1.0f);
            card2.setTranslationZ(z2);
            card2.setClickable((i2 != top || this.snapping || p >= 0.01f) ? false : z);
            i2++;
            i = 0;
        }
    }

    private void cancelSnapAnimation() {
        this.snapToken++;
        if (this.snapAnimator != null) {
            this.snapAnimator.cancel();
            this.snapAnimator = null;
        }
        this.snapping = false;
        this.returning = false;
    }

    private void cancelReturnAnimation() {
        if (this.returning) {
            this.returning = false;
            this.snapToken++;
            if (this.snapAnimator != null) {
                this.snapAnimator.cancel();
                this.snapAnimator = null;
            }
        }
    }

    private void stopSnap() {
        cancelSnapAnimation();
        this.flipValue = 0.0f;
        if (!this.cards.isEmpty()) {
            applyTransforms();
        }
    }

    private void snapBack() {
        if (this.cards.size() <= 1) {
            return;
        }
        cancelSnapAnimation();
        this.snapping = true;
        final int token = this.snapToken + 1;
        this.snapToken = token;
        final float from = this.flipValue;
        ValueAnimator animator = ValueAnimator.ofFloat(0.0f, 1.0f);
        animator.setDuration(180L);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
        final OwnerDeckView f$0 = OwnerDeckView.this; // from class: com.biibiagent.app.OwnerDeckView$$ExternalSyntheticLambda1
            @Override // android.animation.ValueAnimator.AnimatorUpdateListener
            public final void onAnimationUpdate(ValueAnimator valueAnimator) {
                this.f$0.lambda$snapBack$1(token, from, valueAnimator);
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
        final OwnerDeckView f$0 = OwnerDeckView.this; // from class: com.biibiagent.app.OwnerDeckView.1
            @Override // android.animation.AnimatorListenerAdapter, android.animation.Animator.AnimatorListener
            public void onAnimationEnd(Animator animation) {
                if (token != OwnerDeckView.this.snapToken) {
                    return;
                }
                OwnerDeckView.this.snapAnimator = null;
                OwnerDeckView.this.flipValue = 0.0f;
                OwnerDeckView.this.snapping = false;
                OwnerDeckView.this.applyTransforms();
                OwnerDeckView.this.flushPendingOwners();
            }
        });
        this.snapAnimator = animator;
        animator.start();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$snapBack$1(int token, float from, ValueAnimator value) {
        if (token != this.snapToken) {
            return;
        }
        float t = ((Float) value.getAnimatedValue()).floatValue();
        float eased = easeOut(t);
        this.flipValue = (1.0f - eased) * from;
        applyTransforms();
    }

    private void commitSwipe(float direction) {
        if (this.cards.size() > 1 && !this.stack.isEmpty()) {
            cancelSnapAnimation();
            this.snapping = true;
            final int token = this.snapToken + 1;
            this.snapToken = token;
            final int departing = this.stack.get(0).intValue();
            final List<Integer> updated = rotatedOrder();
            final int count = this.cards.size();
            int width = Math.max(1, getWidth());
            final float offscreenX = width * direction * 1.15f;
            final float offscreenY = -NativeTheme.dp(getContext(), 6.0f);
            final float offscreenRotation = direction * 14.9f;
            float[] bottom = restPose(Math.max(0, updated.size() - 1), departing);
            final float[] startX = new float[count];
            final float[] startY = new float[count];
            final float[] startRotation = new float[count];
            final float[] startScale = new float[count];
            for (int i = 0; i < count; i++) {
                OwnerCard card = this.cards.get(i);
                startX[i] = card.getTranslationX();
                startY[i] = card.getTranslationY();
                startRotation[i] = card.getRotation();
                startScale[i] = card.getScaleX();
            }
            ValueAnimator exit = ValueAnimator.ofFloat(0.0f, 1.0f);
            exit.setDuration(170L);
            exit.setInterpolator(new LinearInterpolator());
            exit.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
        final OwnerDeckView f$0 = OwnerDeckView.this; // from class: com.biibiagent.app.OwnerDeckView$$ExternalSyntheticLambda0
                @Override // android.animation.ValueAnimator.AnimatorUpdateListener
                public final void onAnimationUpdate(ValueAnimator valueAnimator) {
                    this.f$0.lambda$commitSwipe$2(token, count, departing, startX, offscreenX, startY, offscreenY, startRotation, offscreenRotation, startScale, updated, valueAnimator);
                }
            });
            exit.addListener(new AnonymousClass2(token, updated, count, departing, offscreenX, bottom, offscreenY, offscreenRotation));
            this.snapAnimator = exit;
            exit.start();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$commitSwipe$2(int token, int count, int departing, float[] startX, float offscreenX, float[] startY, float offscreenY, float[] startRotation, float offscreenRotation, float[] startScale, List updated, ValueAnimator value) {
        if (token != this.snapToken) {
            return;
        }
        float eased = easeOut(((Float) value.getAnimatedValue()).floatValue());
        for (int i = 0; i < count; i++) {
            OwnerCard card = this.cards.get(i);
            if (i == departing) {
                card.setTranslationX(lerp(startX[i], offscreenX, eased));
                card.setTranslationY(lerp(startY[i], offscreenY, eased));
                card.setRotation(lerp(startRotation[i], offscreenRotation, eased));
                card.setScaleX(lerp(startScale[i], 1.0f, eased));
                card.setScaleY(lerp(startScale[i], 1.0f, eased));
                card.setTranslationZ(NativeTheme.dp(getContext(), 30.0f));
            } else {
                int position = Math.max(0, updated.indexOf(Integer.valueOf(i)));
                float[] target = restPose(position, i);
                card.setTranslationX(lerp(startX[i], target[0], eased));
                card.setTranslationY(lerp(startY[i], target[1], eased));
                card.setRotation(lerp(startRotation[i], target[2], eased));
                card.setScaleX(lerp(startScale[i], target[3], eased));
                card.setScaleY(lerp(startScale[i], target[3], eased));
                card.setTranslationZ(-NativeTheme.dp(getContext(), Math.min(2, position)));
            }
            card.setRotationY(0.0f);
        }
    }

    /* JADX INFO: renamed from: com.biibiagent.app.OwnerDeckView$2, reason: invalid class name */
    class AnonymousClass2 extends AnimatorListenerAdapter {
        final /* synthetic */ float[] val$bottom;
        final /* synthetic */ int val$count;
        final /* synthetic */ int val$departing;
        final /* synthetic */ float val$offscreenRotation;
        final /* synthetic */ float val$offscreenX;
        final /* synthetic */ float val$offscreenY;
        final /* synthetic */ int val$token;
        final /* synthetic */ List val$updated;

        AnonymousClass2(int i, List list, int i2, int i3, float f, float[] fArr, float f2, float f3) {
            this.val$token = i;
            this.val$updated = list;
            this.val$count = i2;
            this.val$departing = i3;
            this.val$offscreenX = f;
            this.val$bottom = fArr;
            this.val$offscreenY = f2;
            this.val$offscreenRotation = f3;
        }

        @Override // android.animation.AnimatorListenerAdapter, android.animation.Animator.AnimatorListener
        public void onAnimationEnd(Animator animation) {
            if (this.val$token != OwnerDeckView.this.snapToken) {
                return;
            }
            OwnerDeckView.this.stack.clear();
            OwnerDeckView.this.stack.addAll(this.val$updated);
            OwnerDeckView.this.currentIndex = ((Integer) OwnerDeckView.this.stack.get(0)).intValue();
            OwnerDeckView.this.flipValue = 0.0f;
            OwnerDeckView.this.snapping = false;
            int i = 0;
            while (true) {
                boolean z = true;
                if (i < this.val$count) {
                    OwnerCard ownerCard = (OwnerCard) OwnerDeckView.this.cards.get(i);
                    if (i != OwnerDeckView.this.currentIndex) {
                        z = false;
                    }
                    ownerCard.setClickable(z);
                    i++;
                } else {
                    final OwnerCard card = (OwnerCard) OwnerDeckView.this.cards.get(this.val$departing);
                    final int bottomPosition = Math.max(0, this.val$updated.size() - 1);
                    card.setTranslationZ(-NativeTheme.dp(OwnerDeckView.this.getContext(), 10.0f));
                    OwnerDeckView.this.returning = true;
                    OwnerDeckView ownerDeckView = OwnerDeckView.this;
                    final int returnToken = ownerDeckView.snapToken + 1;
                    ownerDeckView.snapToken = returnToken;
                    ValueAnimator back = ValueAnimator.ofFloat(0.0f, 1.0f);
                    back.setDuration(200L);
                    back.setInterpolator(new LinearInterpolator());
                    final float f = this.val$offscreenX;
                    final float[] fArr = this.val$bottom;
                    final float f2 = this.val$offscreenY;
                    final float f3 = this.val$offscreenRotation;
                    back.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
        final AnonymousClass2 f$0 = AnonymousClass2.this; // from class: com.biibiagent.app.OwnerDeckView$2$$ExternalSyntheticLambda0
                        @Override // android.animation.ValueAnimator.AnimatorUpdateListener
                        public final void onAnimationUpdate(ValueAnimator valueAnimator) {
                            this.f$0.lambda$onAnimationEnd$0(returnToken, card, f, fArr, f2, f3, valueAnimator);
                        }
                    });
                    back.addListener(new AnimatorListenerAdapter() {
        final AnonymousClass2 f$0 = AnonymousClass2.this; // from class: com.biibiagent.app.OwnerDeckView.2.1
                        @Override // android.animation.AnimatorListenerAdapter, android.animation.Animator.AnimatorListener
                        public void onAnimationEnd(Animator animation2) {
                            if (returnToken != OwnerDeckView.this.snapToken) {
                                return;
                            }
                            OwnerDeckView.this.snapAnimator = null;
                            OwnerDeckView.this.returning = false;
                            card.setTranslationZ(-NativeTheme.dp(OwnerDeckView.this.getContext(), Math.min(2, bottomPosition)));
                            OwnerDeckView.this.flushPendingOwners();
                        }
                    });
                    OwnerDeckView.this.snapAnimator = back;
                    back.start();
                    OwnerDeckView.this.performHapticFeedback(1);
                    return;
                }
            }
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$onAnimationEnd$0(int returnToken, OwnerCard card, float offscreenX, float[] bottom, float offscreenY, float offscreenRotation, ValueAnimator value) {
            if (returnToken != OwnerDeckView.this.snapToken) {
                return;
            }
            float b = OwnerDeckView.easeInOut(((Float) value.getAnimatedValue()).floatValue());
            card.setTranslationX(OwnerDeckView.lerp(offscreenX, bottom[0], b));
            card.setTranslationY(OwnerDeckView.lerp(offscreenY, bottom[1], b));
            card.setRotation(OwnerDeckView.lerp(offscreenRotation, bottom[2], b));
            card.setScaleX(OwnerDeckView.lerp(1.0f, bottom[3], b));
            card.setScaleY(OwnerDeckView.lerp(1.0f, bottom[3], b));
            card.setTranslationZ(-NativeTheme.dp(OwnerDeckView.this.getContext(), 10.0f));
        }
    }

    private static float easeOut(float t) {
        float inverse = 1.0f - t;
        return 1.0f - ((inverse * inverse) * inverse);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static float easeInOut(float t) {
        if (t < 0.5f) {
            return 4.0f * t * t * t;
        }
        float p = ((-2.0f) * t) + 2.0f;
        return 1.0f - (((p * p) * p) / 2.0f);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static float lerp(float from, float to, float t) {
        return ((to - from) * t) + from;
    }

    @Override // android.view.ViewGroup
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (this.cards.size() <= 1 || this.snapping) {
            return false;
        }
        if (this.dragging) {
            return true;
        }
        switch (event.getActionMasked()) {
            case 0:
                this.downX = event.getX();
                this.downY = event.getY();
                this.dragging = false;
                this.moved = false;
                return false;
            case 1:
            default:
                return false;
            case 2:
                float dx = event.getX() - this.downX;
                float dy = event.getY() - this.downY;
                if (Math.abs(dx) <= this.touchSlop * 1.2f || Math.abs(dx) <= Math.abs(dy) * 1.15f) {
                    return false;
                }
                cancelReturnAnimation();
                this.dragging = true;
                this.moved = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
        }
    }

    @Override // android.view.View
    public boolean onTouchEvent(MotionEvent event) {
        if (this.cards.size() <= 1) {
            return super.onTouchEvent(event);
        }
        if (this.snapping) {
            return true;
        }
        float distance = Math.max(NativeTheme.dp(getContext(), 90.0f), getWidth() * 0.3f);
        switch (event.getActionMasked()) {
            case 0:
                this.downX = event.getX();
                this.downY = event.getY();
                this.dragging = false;
                this.moved = false;
                return true;
            case 1:
            case 3:
                if (!this.dragging) {
                    if (event.getActionMasked() == 1 && !this.moved && this.currentIndex < this.owners.size() && this.listener != null) {
                        this.listener.onOpenProfile(this.owners.get(this.currentIndex).mid);
                    }
                    return true;
                }
                if (Math.abs(this.flipValue) >= 0.38f) {
                    commitSwipe(this.flipValue < 0.0f ? -1.0f : 1.0f);
                } else {
                    snapBack();
                }
                this.dragging = false;
                return true;
            case 2:
                float dx = event.getX() - this.downX;
                float dy = event.getY() - this.downY;
                if (!this.dragging) {
                    if (Math.abs(dx) <= this.touchSlop || Math.abs(dx) <= Math.abs(dy) * 1.15f) {
                        return true;
                    }
                    cancelReturnAnimation();
                    this.dragging = true;
                    this.moved = true;
                }
                this.flipValue = Math.max(-1.0f, Math.min(1.0f, dx / distance));
                applyTransforms();
                return true;
            default:
                return true;
        }
    }

    private final class RingView extends View {
        private long follower;

        RingView(Context context) {
            super(context);
            this.follower = 0L;
        }

        void setFollower(long value) {
            if (this.follower == value) {
                return;
            }
            this.follower = value;
            invalidate();
        }

        @Override // android.view.View
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() / 2.0f;
            float cy = getHeight() / 2.0f;
            float radius = (Math.min(getWidth(), getHeight()) / 2.0f) - OwnerDeckView.this.ringPaint.getStrokeWidth();
            OwnerDeckView.this.ringRect.set(cx - radius, cy - radius, cx + radius, cy + radius);
            canvas.drawCircle(cx, cy, radius, OwnerDeckView.this.ringTrack);
            int[] colors = NativeTheme.ownerRingColors(getContext(), this.follower);
            OwnerDeckView.this.ringPaint.setShader(new SweepGradient(cx, cy, colors, (float[]) null));
            canvas.drawArc(OwnerDeckView.this.ringRect, -90.0f, 360.0f, false, OwnerDeckView.this.ringPaint);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    final class OwnerCard extends FrameLayout {
        private final ImageView avatar;
        private boolean busy;
        private final TextView follow;
        private boolean following;
        private final View hero;
        private final OwnerGlassBackdropView ambient;
        private final TextView meta;
        private final TextView name;
        FollowAction onFollow;
        VideoOwner owner;
        private final RingView ring;

        OwnerCard(Context context, VideoOwner value) {
            super(context);
            this.following = false;
            this.busy = false;
            this.owner = value;
            setClipChildren(false);
            setClickable(true);
            setCameraDistance(getResources().getDisplayMetrics().density * 900.0f);
            setBackground(NativeTheme.ownerGlassBase(context, 0L, NativeTheme.dp(context, 18.0f)));
            setClipToOutline(true);
            this.ambient = new OwnerGlassBackdropView(context);
            addView(this.ambient, new FrameLayout.LayoutParams(-1, -1));
            FrostedBackdropView blur = new FrostedBackdropView(context);
            blur.setClickable(false);
            blur.setFocusable(false);
            blur.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            blur.setBlurRadiusDp(48.0f);
            blur.setFrameIntervalMs(60L);
            blur.setGpuBlurEnabled(false);
            blur.setFadeBottom(false);
            blur.setTint(NativeTheme.isDark(context) ? 0x40000000 : 0x40FFFFFF);
            blur.setSource(this.ambient);
            addView(blur, new FrameLayout.LayoutParams(-1, -1));
            this.hero = new View(context);
            this.hero.setBackground(NativeTheme.ownerGlassTint(context, 0L));
            addView(this.hero, new FrameLayout.LayoutParams(-1, -1));
            this.ring = OwnerDeckView.this.new RingView(context);
            FrameLayout.LayoutParams ringParams = new FrameLayout.LayoutParams(NativeTheme.dp(context, 60.0f), NativeTheme.dp(context, 60.0f));
            ringParams.leftMargin = NativeTheme.dp(context, 16.0f);
            ringParams.gravity = 8388627;
            addView(this.ring, ringParams);
            this.avatar = new ImageView(context);
            this.avatar.setClipToOutline(true);
            this.avatar.setBackground(NativeTheme.circle(NativeTheme.tertiary(context)));
            FrameLayout.LayoutParams avatarParams = new FrameLayout.LayoutParams(NativeTheme.dp(context, 54.0f), NativeTheme.dp(context, 54.0f));
            avatarParams.leftMargin = NativeTheme.dp(context, 19.0f);
            avatarParams.gravity = 8388627;
            addView(this.avatar, avatarParams);
            this.follow = new TextView(context);
            this.follow.setTextSize(2, 11.5f);
            this.follow.setTypeface(NativeTheme.titleTypeface());
            this.follow.setGravity(17);
            this.follow.setPadding(NativeTheme.dp(context, 14.0f), 0, NativeTheme.dp(context, 14.0f), 0);
            FrameLayout.LayoutParams followParams = new FrameLayout.LayoutParams(-2, NativeTheme.dp(context, 34.0f));
            followParams.gravity = 8388629;
            followParams.rightMargin = NativeTheme.dp(context, 16.0f);
            this.follow.setOnClickListener(new View.OnClickListener() {
        final OwnerCard f$0 = OwnerCard.this; // from class: com.biibiagent.app.OwnerDeckView$OwnerCard$$ExternalSyntheticLambda0
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    this.f$0.lambda$new$0(view);
                }
            });
            addView(this.follow, followParams);
            LinearLayout info = new LinearLayout(context);
            info.setOrientation(1);
            FrameLayout.LayoutParams infoParams = new FrameLayout.LayoutParams(-1, -2);
            infoParams.leftMargin = NativeTheme.dp(context, 88.0f);
            infoParams.rightMargin = NativeTheme.dp(context, 88.0f);
            infoParams.gravity = 8388627;
            addView(info, infoParams);
            this.name = new TextView(context);
            this.name.setTextColor(NativeTheme.foreground(context));
            this.name.setTextSize(2, 18.0f);
            this.name.setTypeface(NativeTheme.boldTypeface());
            this.name.setSingleLine(true);
            this.name.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(this.name, new LinearLayout.LayoutParams(-1, -2));
            this.meta = new TextView(context);
            this.meta.setTextColor(NativeTheme.secondary(context));
            this.meta.setTextSize(2, 9.5f);
            this.meta.setTypeface(NativeTheme.numberTypeface());
            this.meta.setSingleLine(true);
            this.meta.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
            metaParams.topMargin = NativeTheme.dp(context, 2.0f);
            info.addView(this.meta, metaParams);
            update(value);
            updateFollowStyle();
            setOnClickListener(new View.OnClickListener() {
        final OwnerCard f$0 = OwnerCard.this; // from class: com.biibiagent.app.OwnerDeckView$OwnerCard$$ExternalSyntheticLambda1
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    this.f$0.lambda$new$1(view);
                }
            });
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$new$0(View v) {
        final OwnerCard f$0 = OwnerCard.this;
            Haptics.tap(v);
            if (this.busy || this.onFollow == null) {
                return;
            }
            this.onFollow.run(!this.following);
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$new$1(View v) {
        final OwnerCard f$0 = OwnerCard.this;
            Haptics.tap(v);
            if (OwnerDeckView.this.listener != null && OwnerDeckView.this.currentIndex < OwnerDeckView.this.owners.size()) {
                OwnerDeckView.this.listener.onOpenProfile(((VideoOwner) OwnerDeckView.this.owners.get(OwnerDeckView.this.currentIndex)).mid);
            }
        }

        void update(VideoOwner value) {
            this.owner = value;
            this.name.setText(value.name.isEmpty() ? "UP 主" : value.name);
            StringBuilder text = new StringBuilder();
            if (value.mid > 0) {
                text.append("UID ").append(value.mid);
            }
            if (value.follower > 0) {
                if (text.length() > 0) {
                    text.append(" · ");
                }
                text.append(NativeTheme.count(value.follower)).append(" 粉丝");
            }
            if (text.length() == 0 && !value.role.isEmpty()) {
                text.append(value.role);
            }
            this.meta.setText(text.toString());
            this.ambient.setFollowers(value.follower);
            this.hero.setBackground(NativeTheme.ownerGlassTint(getContext(), value.follower));
            this.ring.setFollower(value.follower);
            if (value.face == null || value.face.isEmpty()) {
                this.avatar.setImageResource(android.R.drawable.sym_def_app_icon);
            } else {
                Glide.with(this).load(value.face).transform(new CircleCrop()).into(this.avatar);
            }
        }

        void setFollowing(boolean value) {
            this.following = value;
            updateFollowStyle();
        }

        void setBusy(boolean value) {
            this.busy = value;
            updateFollowStyle();
        }

        private void updateFollowStyle() {
            float f;
            this.follow.setEnabled(!this.busy);
            TextView textView = this.follow;
            if (this.busy) {
                f = 0.55f;
            } else {
                f = this.following ? 0.6f : 1.0f;
            }
            textView.setAlpha(f);
            if (this.following) {
                this.follow.setText("已关注");
                this.follow.setTextColor(NativeTheme.foreground(getContext()));
                GradientDrawable bg = NativeTheme.rounded(
                    NativeTheme.isDark(getContext()) ? 0x33FFFFFF : 0x73FFFFFF, NativeTheme.dp(getContext(), 17.0f));
                bg.setStroke(Math.max(1, NativeTheme.dp(getContext(), 0.8f)),
                    NativeTheme.isDark(getContext()) ? 0x47FFFFFF : 0x8CFFFFFF);
                this.follow.setBackground(bg);
            } else {
                this.follow.setText("关注");
                this.follow.setTextColor(0xFFFFFFFF);
                GradientDrawable bg = NativeTheme.rounded(NativeTheme.TAB_PINK, NativeTheme.dp(getContext(), 17.0f));
                bg.setStroke(Math.max(1, NativeTheme.dp(getContext(), 0.7f)), 0x40FFFFFF);
                this.follow.setBackground(bg);
            }
        }
    }
}
