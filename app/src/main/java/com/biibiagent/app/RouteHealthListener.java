package com.biibiagent.app;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import okhttp3.Call;
import okhttp3.EventListener;
import okhttp3.Protocol;

/* JADX INFO: loaded from: classes3.dex */
final class RouteHealthListener extends EventListener {
    private static final RouteHealthListener INSTANCE = new RouteHealthListener();

    RouteHealthListener() {
    }

    static EventListener get() {
        return INSTANCE;
    }

    @Override // okhttp3.EventListener
    public void connectEnd(Call call, InetSocketAddress address, Proxy proxy, Protocol protocol) {
        RouteHealth.succeeded(call.request().url().host(), ip(address));
    }

    @Override // okhttp3.EventListener
    public void connectFailed(Call call, InetSocketAddress address, Proxy proxy, Protocol protocol, IOException error) {
        RouteHealth.failed(call.request().url().host(), ip(address));
    }

    private static String ip(InetSocketAddress address) {
        return (address == null || address.getAddress() == null) ? "" : address.getAddress().getHostAddress();
    }
}
