package com.github.catvod.crawler;

import android.util.Log;

/** 爬虫日志（M3 与 FongMi 的签名并集）。日志过长时截断，避免 logcat 丢行。 */
public class SpiderDebug {

    private static final String TAG = "SpiderDebug";
    private static final int MAX_LENGTH = 4000;

    public static void log(Throwable th) {
        if (th == null) return;
        try {
            Log.w(TAG, String.valueOf(th.getMessage()), th);
        } catch (Throwable ignored) {
        }
    }

    public static void log(String msg) {
        if (msg == null || msg.isEmpty()) return;
        try {
            Log.d(TAG, trim(msg));
        } catch (Throwable ignored) {
        }
    }

    public static void log(String tag, String msg, Object... args) {
        if (msg == null || msg.isEmpty()) return;
        try {
            Log.d(tag == null ? TAG : tag, trim(args != null && args.length > 0 ? String.format(msg, args) : msg));
        } catch (Throwable ignored) {
        }
    }

    /** M3 兼容：部分旧 jar 调用它取错误码文案。 */
    public static String ec(int i) {
        return "";
    }

    private static String trim(String message) {
        return message.length() <= MAX_LENGTH ? message : message.substring(0, MAX_LENGTH) + " [" + message.length() + " chars]";
    }
}
