package com.biibiagent.app;

/* JADX INFO: compiled from: D8$$SyntheticClass */
/* JADX INFO: loaded from: classes3.dex */
public final /* synthetic */ class FeedView$$ExternalSyntheticLambda7 implements Runnable {
    public final /* synthetic */ FeedView f$0;

    public /* synthetic */ FeedView$$ExternalSyntheticLambda7(FeedView feedView) {
        this.f$0 = feedView;
    }

    @Override // java.lang.Runnable
    public final void run() {
        this.f$0.flushDeferredRows();
    }
}
