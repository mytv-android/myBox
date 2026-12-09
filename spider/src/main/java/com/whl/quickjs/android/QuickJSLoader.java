package com.whl.quickjs.android;

import android.util.Log;

import com.whl.quickjs.wrapper.QuickJSContext;

import java.util.concurrent.Callable;

/**
 * 替代 {@code wang.harlon.quickjs:wrapper-android} 里的同名类（公开 API 与 3.2.3 一致：{@link #init()}、
 * {@code initConsoleLog}、{@link #startRedirectingStdoutStderr}）。
 *
 * <p>myBox 不把 {@code libquickjs-android-wrapper.so} 打进安装包，而是作为「JS 引擎」运行组件按需下载
 * （components/quickjs）。原版 {@code init()} 是 {@code System.loadLibrary}，只会去应用自己的原生库目录找；
 * 这里改成由宿主提供 .so 的绝对路径（{@link #libraryProvider}，必要时先下载组件）再 {@code System.load}。
 * TVBoxOS-M3 系的爬虫 jar 自己调用 {@code QuickJSLoader.init()} 时同样走到这里。
 *
 * <p>{@code System.load} 由本类调用，原生库因此归属宿主的 ClassLoader，与 {@code com.whl.quickjs.wrapper.*}
 * （wrapper-java，随宿主打包）一致；本类的 native 方法按同一个全限定名绑定。
 */
public final class QuickJSLoader {

    /** 宿主设置：返回 {@code libquickjs-android-wrapper.so} 的绝对路径（阻塞，可能先下载组件）。为空时按原版从应用原生库目录加载。 */
    public static volatile Callable<String> libraryProvider;

    private static boolean loaded;

    public static synchronized void init() {
        if (loaded) return;
        Callable<String> provider = libraryProvider;
        if (provider == null) {
            System.loadLibrary("quickjs-android-wrapper");
        } else {
            String path;
            try {
                path = provider.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
            System.load(path);
        }
        loaded = true;
    }

    public static void initConsoleLog(QuickJSContext context) {
        initConsoleLog(context, new LogcatConsole("quickjs"));
    }

    public static void initConsoleLog(QuickJSContext context, String tag) {
        initConsoleLog(context, new LogcatConsole(tag));
    }

    public static void initConsoleLog(QuickJSContext context, QuickJSContext.Console console) {
        context.setConsole(console);
    }

    public static native void startRedirectingStdoutStderr(String tag);

    static final class LogcatConsole implements QuickJSContext.Console {
        private final String tag;

        LogcatConsole(String tag) {
            this.tag = tag;
        }

        @Override
        public void log(String info) {
            Log.d(tag, info);
        }

        @Override
        public void info(String info) {
            Log.i(tag, info);
        }

        @Override
        public void warn(String info) {
            Log.w(tag, info);
        }

        @Override
        public void error(String info) {
            Log.e(tag, info);
        }
    }
}
