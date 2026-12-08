package com.github.catvod.net;

import android.annotation.SuppressLint;

import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import okhttp3.Call;
import okhttp3.FormBody;
import okhttp3.Headers;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 爬虫共用的 OkHttp 客户端（FongMi {@code com.github.catvod.net.OkHttp} 的方法集，静态签名对齐）。
 * <p>
 * 基础客户端由宿主注入（{@link #set(OkHttpClient)}，即 {@code SpiderVodSourceProvider} 收到的 client），
 * 在它之上：DNS 换成 {@link OkDns}（支持 hosts 覆盖）、证书校验放宽 —— 与 FongMi / M3 一致，
 * 大量爬虫站点用自签或过期证书，严格校验会让它们整体不可用。
 * FongMi 里以 {@code androidx.collection.ArrayMap} 为参数的重载在这里用 {@link Map}（myBox 不引入 androidx.collection）。
 */
public class OkHttp {

    public static final String VERSION = okhttp3.OkHttp.VERSION;
    private static final int TIMEOUT = 15;

    private static volatile OkHttpClient base;
    private static volatile OkHttpClient client;
    private static final OkDns DNS = new OkDns();

    private static class Loader {
        static volatile OkHttp INSTANCE = new OkHttp();
    }

    public static OkHttp get() {
        return Loader.INSTANCE;
    }

    /** 宿主注入基础客户端（拦截器、代理、DoH 等沿用宿主配置）。 */
    public static synchronized void set(OkHttpClient value) {
        base = value;
        client = null;
        DNS.setDelegate(value == null ? null : value.dns());
    }

    public static OkDns dns() {
        return DNS;
    }

    public static synchronized OkHttpClient client() {
        if (client != null) return client;
        OkHttpClient.Builder builder = base == null ? new OkHttpClient.Builder()
                .connectTimeout(TIMEOUT, TimeUnit.SECONDS)
                .readTimeout(TIMEOUT, TimeUnit.SECONDS)
                .writeTimeout(TIMEOUT, TimeUnit.SECONDS) : base.newBuilder();
        builder.dns(DNS).hostnameVerifier((hostname, session) -> true);
        X509TrustManager trust = trustAll();
        SSLSocketFactory factory = sslFactory(trust);
        if (factory != null) builder.sslSocketFactory(factory, trust);
        return client = builder.build();
    }

    public static OkHttpClient player() {
        return client();
    }

    public static OkHttpClient client(long timeout) {
        return client(true, timeout);
    }

    public static OkHttpClient noRedirect() {
        return client(false, TIMEOUT * 1000L);
    }

    public static OkHttpClient noRedirect(long timeout) {
        return client(false, timeout);
    }

    /** [timeout] 毫秒。 */
    public static OkHttpClient client(boolean redirect, long timeout) {
        return client().newBuilder()
                .followRedirects(redirect)
                .followSslRedirects(redirect)
                .connectTimeout(timeout, TimeUnit.MILLISECONDS)
                .readTimeout(timeout, TimeUnit.MILLISECONDS)
                .writeTimeout(timeout, TimeUnit.MILLISECONDS)
                .build();
    }

    public static String string(String url) {
        return string(url, null);
    }

    public static String string(String url, Map<String, String> headers) {
        if (url == null || !url.startsWith("http")) return "";
        try (Response response = newCall(url, headers).execute()) {
            return response.body().string();
        } catch (Exception e) {
            return "";
        }
    }

    public static Call newCall(String url) {
        return client().newCall(new Request.Builder().url(url).build());
    }

    public static Call newCall(String url, String tag) {
        return client().newCall(new Request.Builder().url(url).tag(tag).build());
    }

    public static Call newCall(OkHttpClient client, String url) {
        return client.newCall(new Request.Builder().url(url).build());
    }

    public static Call newCall(OkHttpClient client, String url, String tag) {
        return client.newCall(new Request.Builder().url(url).tag(tag).build());
    }

    public static Call newCall(String url, Map<String, String> headers) {
        return client().newCall(new Request.Builder().url(url).headers(headers(headers)).build());
    }

    public static Call newCall(String url, Map<String, String> headers, Map<String, String> params) {
        HttpUrl.Builder builder = Objects.requireNonNull(HttpUrl.parse(url)).newBuilder();
        if (params != null) for (Map.Entry<String, String> entry : params.entrySet()) builder.addQueryParameter(entry.getKey(), entry.getValue());
        return client().newCall(new Request.Builder().url(builder.build()).headers(headers(headers)).build());
    }

    public static Call newCall(String url, Map<String, String> headers, RequestBody body) {
        return client().newCall(new Request.Builder().url(url).headers(headers(headers)).post(body).build());
    }

    public static Call newCall(String url, RequestBody body, String tag) {
        return client().newCall(new Request.Builder().url(url).post(body).tag(tag).build());
    }

    public static Call newCall(OkHttpClient client, String url, RequestBody body) {
        return client.newCall(new Request.Builder().url(url).post(body).build());
    }

    public static void cancel(String tag) {
        cancel(client(), tag);
    }

    public static void cancel(OkHttpClient client, String tag) {
        if (tag == null) return;
        for (Call call : client.dispatcher().queuedCalls()) if (tag.equals(call.request().tag())) call.cancel();
        for (Call call : client.dispatcher().runningCalls()) if (tag.equals(call.request().tag())) call.cancel();
    }

    public static void cancelAll() {
        cancelAll(client());
    }

    public static void cancelAll(OkHttpClient client) {
        client.dispatcher().cancelAll();
    }

    public static FormBody toBody(Map<String, String> params) {
        FormBody.Builder body = new FormBody.Builder();
        if (params != null) for (Map.Entry<String, String> entry : params.entrySet()) body.add(entry.getKey(), entry.getValue() == null ? "" : entry.getValue());
        return body.build();
    }

    public void clear() {
        DNS.clear();
    }

    static Headers headers(Map<String, String> map) {
        Headers.Builder builder = new Headers.Builder();
        if (map == null) return builder.build();
        for (Map.Entry<String, String> entry : map.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            try {
                builder.set(entry.getKey(), entry.getValue());
            } catch (IllegalArgumentException e) {
                // 值里有中文等非 ASCII 字符：原样发送；名字非法则只跳过该条
                try {
                    builder.addUnsafeNonAscii(entry.getKey(), entry.getValue());
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return builder.build();
    }

    @SuppressLint("CustomX509TrustManager")
    private static X509TrustManager trustAll() {
        return new X509TrustManager() {
            @SuppressLint("TrustAllX509TrustManager")
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {
            }

            @SuppressLint("TrustAllX509TrustManager")
            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };
    }

    private static SSLSocketFactory sslFactory(X509TrustManager trust) {
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[]{trust}, new SecureRandom());
            return context.getSocketFactory();
        } catch (Exception e) {
            return null;
        }
    }
}
