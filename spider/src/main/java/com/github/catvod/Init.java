package com.github.catvod;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * FongMi 旧版宿主的 {@code com.github.catvod.Init}（2026-10 之前的 SDK）：{@code set(Context)} / {@code context()}。
 * 另补上早期 CatVodSpider 里同名工具常被调用的 {@code run}/{@code execute}/{@code getActivity}。
 * 状态统一放在 {@link Runtime}。
 */
public class Init {

    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();

    public static void set(Context context) {
        Runtime.set(context);
    }

    public static void init(Context context) {
        Runtime.set(context);
    }

    public static Context context() {
        return Runtime.context();
    }

    public static Activity getActivity() {
        return Runtime.activity();
    }

    public static void run(Runnable runnable) {
        HANDLER.post(runnable);
    }

    public static void run(Runnable runnable, int delay) {
        HANDLER.postDelayed(runnable, delay);
    }

    public static void execute(Runnable runnable) {
        EXECUTOR.execute(runnable);
    }
}
