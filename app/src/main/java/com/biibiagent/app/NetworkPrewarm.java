package com.biibiagent.app;

import java.net.UnknownHostException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/* JADX INFO: loaded from: classes3.dex */
final class NetworkPrewarm {
    private static final String[] HOSTS = {"api.bilibili.com", "comment.bilibili.com", "upos-sz-mirrorcosov.bilivideo.com", "upos-hz-mirrorakam.akamaized.net", "i0.hdslb.com"};
    private static volatile boolean started;

    private NetworkPrewarm() {
    }

    static void start() {
        if (started) {
            return;
        }
        started = true;
        ExecutorService pool = Executors.newFixedThreadPool(2, new ThreadFactory() {
            @Override // java.util.concurrent.ThreadFactory
            public final Thread newThread(Runnable runnable) {
                return NetworkPrewarm.lambda$start$0(runnable);
            }
        });
        for (final String host : HOSTS) {
            pool.execute(new Runnable() {
                @Override // java.lang.Runnable
                public final void run() {
                    try {
                        RobustDns.get().lookup(host);
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
        pool.shutdown();
    }

    static /* synthetic */ Thread lambda$start$0(Runnable r) {
        Thread thread = new Thread(r, "biibiagent-net-prewarm");
        thread.setDaemon(true);
        return thread;
    }
}
