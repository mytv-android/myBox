package com.github.catvod;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 爬虫运行时的宿主状态（FongMi 新版 SDK 的 {@code com.github.catvod.Runtime}，签名逐一对齐）。
 * myBox 里它也是 {@link Init}、{@code Path}、{@code Prefers} 等工具类取 Context 的唯一来源；
 * {@code SpiderVodSourceProvider} 创建时调用 {@link #set(Context)}，并自动跟踪前台 Activity。
 */
public class Runtime {

    private static volatile Context context;
    private static volatile Supplier<Activity> activity = Runtime::trackedActivity;
    private static volatile Consumer<String> toast;
    private static volatile BiFunction<String, Function<String, CompletableFuture<String>>, CompletableFuture<String>> dialog;
    private static volatile WeakReference<Activity> current = new WeakReference<>(null);
    private static boolean tracking;

    public static void set(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext() == null ? ctx : ctx.getApplicationContext();
        context = app;
        if (ctx instanceof Activity) current = new WeakReference<>((Activity) ctx);
        track(app);
    }

    public static Context context() {
        Context ctx = context;
        if (ctx == null) throw new IllegalStateException("爬虫运行时尚未初始化（Runtime.set 未调用）");
        return ctx;
    }

    /** 未初始化时返回 null（宿主内部使用，不属于 SDK 签名）。 */
    public static Context contextOrNull() {
        return context;
    }

    public static void setActivity(Supplier<Activity> supplier) {
        activity = supplier == null ? Runtime::trackedActivity : supplier;
    }

    public static Activity activity() {
        try {
            return activity.get();
        } catch (Throwable th) {
            return null;
        }
    }

    public static void setToast(Consumer<String> consumer) {
        toast = consumer;
    }

    public static void toast(String message) {
        if (message == null || message.isEmpty()) return;
        Consumer<String> handler = toast;
        if (handler != null) {
            handler.accept(message);
            return;
        }
        Context ctx = context;
        if (ctx == null) return;
        new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show());
    }

    public static void setDialog(BiFunction<String, Function<String, CompletableFuture<String>>, CompletableFuture<String>> handler) {
        dialog = handler;
    }

    /** 宿主没有注册对话框实现时返回失败的 future（爬虫按「不支持」处理）。 */
    public static CompletableFuture<String> dialog(String options, Function<String, CompletableFuture<String>> callback) {
        BiFunction<String, Function<String, CompletableFuture<String>>, CompletableFuture<String>> handler = dialog;
        if (handler != null) return handler.apply(options, callback);
        CompletableFuture<String> future = new CompletableFuture<>();
        future.completeExceptionally(new UnsupportedOperationException("当前客户端不支持爬虫对话框"));
        return future;
    }

    private static Activity trackedActivity() {
        return current.get();
    }

    private static synchronized void track(Context app) {
        if (tracking || !(app instanceof Application)) return;
        tracking = true;
        ((Application) app).registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity a, Bundle b) {
                current = new WeakReference<>(a);
            }

            @Override
            public void onActivityStarted(Activity a) {
            }

            @Override
            public void onActivityResumed(Activity a) {
                current = new WeakReference<>(a);
            }

            @Override
            public void onActivityPaused(Activity a) {
            }

            @Override
            public void onActivityStopped(Activity a) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity a, Bundle b) {
            }

            @Override
            public void onActivityDestroyed(Activity a) {
                if (current.get() == a) current = new WeakReference<>(null);
            }
        });
    }
}
