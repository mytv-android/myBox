package com.github.catvod.crawler;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.util.Base64;
import android.view.Surface;
import android.view.WindowManager;

import com.github.catvod.Runtime;
import com.github.catvod.net.OkHttp;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.github.mytv.box.tvbox.LocalEndpoint;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import okhttp3.FormBody;
import okhttp3.Headers;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * TVBoxOS-M3 的「宿主反向注入能力」（规范 §4.3.3.1）：宿主在 {@code init} 之前调用
 * {@link Spider#initApi(SpiderApi)} 把它交给爬虫。
 * <p>
 * 移植自 TVBoxOS-M3 {@code app/src/main/java/com/github/catvod/crawler/SpiderApi.java}（AGPL-3.0）。
 * 与原版的差异：{@link #multiReq} 单项失败只让该项为空串，不再让整批结果变成 {@code ""}（规范 §11.4 第 30 条）。
 */
public class SpiderApi {

    private static final int MAX_THREADS = 6;

    /** 本地服务根地址，形如 {@code http://127.0.0.1:9978/}（带结尾斜杠，与 M3 的 ControlManager 一致）。 */
    public String getAddress(boolean local) {
        try {
            return LocalEndpoint.INSTANCE.baseUrl(local) + "/";
        } catch (Throwable th) {
            return "";
        }
    }

    public String getPort() {
        return String.valueOf(LocalEndpoint.INSTANCE.getPort());
    }

    public void log(String msg) {
        SpiderDebug.log(msg);
    }

    public int getScreenOrientation() {
        try {
            Activity activity = Runtime.activity();
            Context context = activity == null ? Runtime.context() : activity;
            int orientation = context.getResources().getConfiguration().orientation;
            int rotation = Surface.ROTATION_0;
            WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            if (wm != null && wm.getDefaultDisplay() != null) rotation = wm.getDefaultDisplay().getRotation();
            if (orientation == Configuration.ORIENTATION_PORTRAIT) return ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
            if (orientation == Configuration.ORIENTATION_LANDSCAPE) {
                return rotation == Surface.ROTATION_90 ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
            }
            return ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
        } catch (Throwable th) {
            return ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
        }
    }

    /** 并发批量请求，最多 6 线程，结果顺序与输入一致。每项 {@code {url, method, headers, data, postType}}。 */
    public String multiReq(JsonArray array) {
        if (array == null || array.size() == 0) return "";
        ExecutorService executor = Executors.newFixedThreadPool(Math.min(array.size(), MAX_THREADS));
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (JsonElement element : array) {
                if (!element.isJsonObject()) continue;
                JsonObject obj = element.getAsJsonObject();
                futures.add(executor.submit(() -> request(obj)));
            }
            JsonArray result = new JsonArray();
            for (Future<String> future : futures) {
                String text;
                try {
                    text = future.get();
                } catch (Throwable th) {
                    text = "";
                }
                result.add(toResult(text));
            }
            return result.toString();
        } finally {
            executor.shutdown();
        }
    }

    /** 把网页交还宿主解析：{@code proxy://go=SuperParse&flag=<flag>&url=<URL_SAFE_BASE64(url)>}。 */
    public String webParse(String url, String flag) {
        if (url == null || url.isEmpty()) return "";
        String encoded = Base64.encodeToString(url.getBytes(StandardCharsets.UTF_8), Base64.DEFAULT | Base64.URL_SAFE | Base64.NO_WRAP);
        return "proxy://go=SuperParse&flag=" + (flag == null ? "" : flag) + "&url=" + encoded;
    }

    private static String request(JsonObject obj) {
        try {
            String url = string(obj, "url");
            if (url.isEmpty()) return "";
            Request.Builder builder = new Request.Builder().url(url).headers(headers(obj.get("headers")));
            if ("POST".equalsIgnoreCase(string(obj, "method"))) builder.post(body(obj));
            try (Response response = OkHttp.client().newCall(builder.build()).execute()) {
                return response.body().string();
            }
        } catch (Throwable th) {
            return "";
        }
    }

    private static JsonElement toResult(String text) {
        if (text == null) return new JsonPrimitive("");
        String trim = text.trim();
        if (trim.startsWith("{") || trim.startsWith("[")) {
            try {
                return JsonParser.parseString(trim);
            } catch (Throwable ignored) {
            }
        }
        return new JsonPrimitive(text);
    }

    private static RequestBody body(JsonObject obj) {
        JsonElement data = obj.get("data");
        if (data == null || data.isJsonNull()) return RequestBody.create(new byte[0], (MediaType) null);
        if ("form".equalsIgnoreCase(string(obj, "postType")) && data.isJsonObject()) {
            FormBody.Builder builder = new FormBody.Builder();
            for (Map.Entry<String, JsonElement> entry : data.getAsJsonObject().entrySet()) {
                JsonElement value = entry.getValue();
                builder.add(entry.getKey(), value.isJsonPrimitive() ? value.getAsString() : value.toString());
            }
            return builder.build();
        }
        String text = data.isJsonPrimitive() ? data.getAsString() : data.toString();
        MediaType type = data.isJsonPrimitive() ? null : MediaType.parse("application/json; charset=utf-8");
        return RequestBody.create(text, type);
    }

    private static Headers headers(JsonElement element) {
        Headers.Builder builder = new Headers.Builder();
        if (element == null || !element.isJsonObject()) return builder.build();
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            try {
                JsonElement value = entry.getValue();
                builder.add(entry.getKey(), value.isJsonPrimitive() ? value.getAsString() : value.toString());
            } catch (Throwable ignored) {
                // 非法头只跳过该条
            }
        }
        return builder.build();
    }

    private static String string(JsonObject obj, String key) {
        JsonElement element = obj.get(key);
        return element == null || element.isJsonNull() ? "" : element.isJsonPrimitive() ? element.getAsString() : element.toString();
    }
}
