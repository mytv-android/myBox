package com.github.catvod.crawler;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;

import com.github.catvod.Proxy;
import com.github.catvod.Runtime;
import com.github.catvod.net.Net;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Dialog;
import com.github.catvod.utils.Js;
import com.github.catvod.utils.Local;

import org.json.JSONObject;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import okhttp3.Dns;
import okhttp3.OkHttpClient;

/**
 * 爬虫基类（宿主侧）。公开 jar 以 compileOnly 方式编译，运行时按类名与方法签名链接到这里，
 * 所以这里是 TVBoxOS-M3 与 FongMi（旧版 + 2026-10 之后的新版 SDK）两套签名的并集：
 * <ul>
 *   <li>M3：{@code empty}、{@code mContext}、{@code initApi(SpiderApi)}、{@code proxyLocal}、{@code cancelByTag}、静态 {@code client()}；</li>
 *   <li>FongMi 旧版：{@code safeDns()}、{@code throws Exception} 的各内容方法；</li>
 *   <li>FongMi 新版：{@code net}/{@code local}/{@code js} 字段、{@code prepare}、{@code proxyUrl}、{@code dialog}、{@code danmaku}。</li>
 * </ul>
 * 刻意不声明为 abstract（M3 是具体类），否则按 M3 编译、直接 new 子类以外方式实例化的 jar 会出错。
 * 内容方法默认返回空串：宿主把空串当作「没有数据」。
 * <p>
 * 移植说明：方法集合与默认行为对照 TVBoxOS-M3 {@code com.github.catvod.crawler.Spider}（AGPL-3.0）
 * 与 FongMi/TV {@code catvod/.../crawler/Spider.java}（GPL-3.0）。
 */
public class Spider implements AutoCloseable {

    /** M3：部分 jar 直接引用这个静态字段当作空对象。 */
    public static JSONObject empty = new JSONObject();

    /** M3：init(Context) 记录的上下文，子类可以直接读。 */
    protected static Context mContext;

    public String siteKey;
    public Net net;
    public Local local;
    public final Js js = new Js();
    private final Dialog dialog = new Dialog();

    /** FongMi 新版：宿主创建实例后调用，注入站点 key 与按站点隔离的网络/存储。 */
    public final void prepare(String key) {
        siteKey = key;
        if (net == null) net = new Net(null, key);
        if (local == null) local = new Local(key);
    }

    public void init(Context context) throws Exception {
        mContext = context;
    }

    public void init(Context context, String extend) throws Exception {
        init(context);
    }

    /** M3：在 init 之前注入宿主能力（multiReq / webParse …）。 */
    public void initApi(SpiderApi api) {
    }

    public String homeContent(boolean filter) throws Exception {
        return "";
    }

    public String homeVideoContent() throws Exception {
        return "";
    }

    public String categoryContent(String tid, String pg, boolean filter, HashMap<String, String> extend) throws Exception {
        return "";
    }

    public String detailContent(List<String> ids) throws Exception {
        return "";
    }

    public String searchContent(String key, boolean quick) throws Exception {
        return "";
    }

    public String searchContent(String key, boolean quick, String pg) throws Exception {
        return searchContent(key, quick);
    }

    public String playerContent(String flag, String id, List<String> vipFlags) throws Exception {
        return "";
    }

    public String liveContent(String url) throws Exception {
        return "";
    }

    public boolean manualVideoCheck() throws Exception {
        return false;
    }

    public boolean isVideoFormat(String url) throws Exception {
        return false;
    }

    /** M3：覆写 proxyLocal 或 proxy 任一个都生效，宿主永远调 proxy。 */
    public Object[] proxyLocal(Map<String, String> params) throws Exception {
        return null;
    }

    public Object[] proxy(Map<String, String> params) throws Exception {
        return proxyLocal(params);
    }

    public String action(String action) throws Exception {
        return null;
    }

    public AutoCloseable danmaku(String id, Consumer<JSONObject> emit) throws Exception {
        throw new UnsupportedOperationException("该爬虫不支持实时弹幕");
    }

    public void cancelByTag() {
    }

    public void destroy() {
    }

    @Override
    public void close() {
        closeDialog();
        try {
            js.close();
        } catch (Throwable ignored) {
        }
        try {
            if (net != null) net.close();
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ 宿主能力

    public static Dns safeDns() {
        return OkHttp.dns();
    }

    public static OkHttpClient client() {
        return OkHttp.client();
    }

    public Activity getActivity() {
        return Runtime.activity();
    }

    public JSONObject dialog(JSONObject options) throws Exception {
        return dialog(options, null);
    }

    public JSONObject dialog(JSONObject options, Dialog.Callback callback) throws Exception {
        return dialog.show(options, callback);
    }

    public final void closeDialog() {
        dialog.close();
    }

    public String proxyUrl() {
        return proxyUrl(Collections.emptyMap());
    }

    public String proxyUrl(Map<String, String> params) {
        return proxyUrl(params, true);
    }

    /** FongMi 新版：{@code http://127.0.0.1:<port>/proxy?do=jar&siteKey=<key>&…}，do / siteKey 是保留参数。 */
    public String proxyUrl(Map<String, String> params, boolean local) {
        if (params == null) params = Collections.emptyMap();
        Uri.Builder url = Uri.parse(Proxy.getUrl(local)).buildUpon();
        url.appendQueryParameter("do", "jar");
        url.appendQueryParameter("siteKey", siteKey == null ? "" : siteKey);
        for (Map.Entry<String, String> entry : params.entrySet()) {
            String name = entry.getKey();
            if ("do".equals(name) || "siteKey".equals(name)) throw new IllegalArgumentException("Reserved proxy parameter");
            url.appendQueryParameter(name, entry.getValue());
        }
        return url.build().toString();
    }

    public String danmakuUrl(String id) {
        return danmakuUrl(siteKey, id);
    }

    public static String danmakuUrl(String siteKey, String id) {
        if (siteKey == null || siteKey.isEmpty() || id == null || id.isEmpty()) throw new IllegalArgumentException("Danmaku requires a site key and ID");
        return new Uri.Builder().scheme("spider").authority(siteKey).appendPath(id).build().toString();
    }
}
