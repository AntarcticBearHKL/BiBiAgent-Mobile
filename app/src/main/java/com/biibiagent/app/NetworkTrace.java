package com.biibiagent.app;

import android.util.Log;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.Call;
import okhttp3.Connection;
import okhttp3.EventListener;
import okhttp3.Handshake;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;

/* JADX INFO: loaded from: classes3.dex */
final class NetworkTrace extends EventListener {
    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);
    private static final String TAG = "BiiBiiAgentNet";
    private long connectStartNs;
    private boolean connected;
    private String connectedIp;
    private long dnsStartNs;
    private String host;
    private final int id;
    private final String label;
    private String path;
    private long responseStartNs;
    private long sendStartNs;
    private final long startNs;
    private long tlsStartNs;

    static final class Factory implements EventListener.Factory {
        private final String label;

        Factory(String label) {
            this.label = label;
        }

        @Override // okhttp3.EventListener.Factory
        public EventListener create(Call call) {
            return new NetworkTrace(this.label);
        }
    }

    private NetworkTrace(String label) {
        this.id = NEXT_ID.getAndIncrement();
        this.startNs = System.nanoTime();
        this.host = "?";
        this.path = "";
        this.connectedIp = "";
        this.label = label;
    }

    private long now() {
        return System.nanoTime();
    }

    private long since(long start) {
        return Math.max(0L, (now() - start) / 1000000);
    }

    private String prefix() {
        return "#" + this.id + " " + this.label + " " + this.host + this.path;
    }

    @Override // okhttp3.EventListener
    public void callStart(Call call) {
        this.host = call.request().url().host();
        this.path = call.request().url().encodedPath();
        Log.i(TAG, prefix() + " start");
    }

    @Override // okhttp3.EventListener
    public void dnsStart(Call call, String domainName) {
        this.dnsStartNs = now();
        Log.i(TAG, prefix() + " dns start");
    }

    @Override // okhttp3.EventListener
    public void dnsEnd(Call call, String domainName, List<InetAddress> addresses) {
        String first = (addresses == null || addresses.isEmpty()) ? "none" : addresses.get(0).getHostAddress();
        Log.i(TAG, prefix() + " dns=" + since(this.dnsStartNs) + "ms ip=" + first);
    }

    @Override // okhttp3.EventListener
    public void connectStart(Call call, InetSocketAddress address, Proxy proxy) {
        this.connectStartNs = now();
        Log.i(TAG, prefix() + " tcp start " + address);
    }

    @Override // okhttp3.EventListener
    public void connectEnd(Call call, InetSocketAddress address, Proxy proxy, Protocol protocol) {
        this.connected = true;
        this.connectedIp = ip(address);
        RouteHealth.succeeded(this.host, ip(address));
        Log.i(TAG, prefix() + " tcp=" + since(this.connectStartNs) + "ms " + address + " proto=" + protocol);
    }

    @Override // okhttp3.EventListener
    public void connectFailed(Call call, InetSocketAddress address, Proxy proxy, Protocol protocol, IOException error) {
        RouteHealth.failed(this.host, ip(address));
        Log.w(TAG, prefix() + " tcp failed " + address + " " + error);
    }

    private static String ip(InetSocketAddress address) {
        return (address == null || address.getAddress() == null) ? "" : address.getAddress().getHostAddress();
    }

    @Override // okhttp3.EventListener
    public void secureConnectStart(Call call) {
        this.tlsStartNs = now();
        Log.i(TAG, prefix() + " tls start");
    }

    @Override // okhttp3.EventListener
    public void secureConnectEnd(Call call, Handshake handshake) {
        String version = handshake == null ? "?" : handshake.tlsVersion().javaName();
        String cipher = handshake != null ? handshake.cipherSuite().javaName() : "?";
        Log.i(TAG, prefix() + " tls=" + since(this.tlsStartNs) + "ms " + version + " " + cipher);
    }

    @Override // okhttp3.EventListener
    public void connectionAcquired(Call call, Connection connection) {
        if (!this.connected) {
            this.connectedIp = ip(connection.route().socketAddress());
            Log.i(TAG, prefix() + " conn reused " + connection.route().socketAddress() + " proto=" + connection.protocol());
        }
    }

    @Override // okhttp3.EventListener
    public void requestHeadersStart(Call call) {
        this.sendStartNs = now();
    }

    @Override // okhttp3.EventListener
    public void requestHeadersEnd(Call call, Request request) {
        Log.i(TAG, prefix() + " send=" + since(this.sendStartNs) + "ms");
    }

    @Override // okhttp3.EventListener
    public void responseHeadersStart(Call call) {
        this.responseStartNs = now();
        long ttfb = since(this.startNs);
        long wait = this.sendStartNs == 0 ? ttfb : since(this.sendStartNs);
        Log.i(TAG, prefix() + " ttfb=" + ttfb + "ms wait=" + wait + "ms");
    }

    @Override // okhttp3.EventListener
    public void responseHeadersEnd(Call call, Response response) {
        Log.i(TAG, prefix() + " code=" + response.code());
    }

    @Override // okhttp3.EventListener
    public void responseBodyEnd(Call call, long byteCount) {
        Log.i(TAG, prefix() + " body=" + since(this.responseStartNs) + "ms bytes=" + byteCount);
    }

    @Override // okhttp3.EventListener
    public void callEnd(Call call) {
        Log.i(TAG, prefix() + " total=" + since(this.startNs) + "ms");
    }

    @Override // okhttp3.EventListener
    public void callFailed(Call call, IOException error) {
        if (((error instanceof InterruptedIOException) || (error instanceof SocketTimeoutException)) && !this.connectedIp.isEmpty()) {
            RouteHealth.failed(this.host, this.connectedIp);
        }
        Log.w(TAG, prefix() + " total=" + since(this.startNs) + "ms failed=" + error);
    }
}
