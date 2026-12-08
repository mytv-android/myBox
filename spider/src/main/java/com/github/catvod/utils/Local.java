package com.github.catvod.utils;

import android.content.Context;
import android.content.SharedPreferences;

import com.github.catvod.Runtime;

/**
 * 爬虫的站点级键值存储（FongMi 新版 SDK {@code spider.local}，签名对齐）。
 * 每个站点一个 SharedPreferences 文件：{@code spider_local_<sha256(siteKey)>}。
 */
public final class Local {

    private final String name;

    public Local(String siteKey) {
        name = "spider_local_" + Crypto.sha256(siteKey == null || siteKey.isEmpty() ? "_" : siteKey);
    }

    public String get(String key) {
        return key == null ? null : prefs().getString(key, null);
    }

    public void set(String key, String value) {
        if (key == null || key.isEmpty()) throw new IllegalArgumentException("Local requires a nonempty key");
        prefs().edit().putString(key, value).apply();
    }

    public void delete(String key) {
        if (key != null) prefs().edit().remove(key).apply();
    }

    public void clear() {
        prefs().edit().clear().apply();
    }

    private SharedPreferences prefs() {
        return Runtime.context().getSharedPreferences(name, Context.MODE_PRIVATE);
    }
}
