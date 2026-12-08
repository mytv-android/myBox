package com.github.catvod.net;

import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

import okhttp3.Call;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 文件下载（FongMi {@code Download} 的常用子集：create / start / pause / cancel / get）。
 * 方法名与回调接口对齐 FongMi/TV {@code catvod/.../net/Download.java}（GPL-3.0）；
 * 不支持断点续传与多线程分段，{@code pause} 等同取消。回调在主线程执行。
 */
public final class Download implements AutoCloseable {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Request request;
    private final File target;
    private volatile Call call;
    private volatile boolean canceled;
    private volatile long speed;

    public static Download create(String url, File target) {
        return new Download(url, target);
    }

    public Download(String url, File target) {
        this(new Request.Builder().url(url).build(), target);
    }

    public Download(Request request, File target) {
        this.request = request;
        this.target = target;
    }

    /** 同步下载，失败抛异常时返回 null。 */
    public File get() {
        try {
            write(null);
            return target;
        } catch (IOException e) {
            return null;
        }
    }

    public void start(Callback callback) {
        new Thread(() -> {
            try {
                write(callback);
                MAIN.post(() -> callback.success(target));
            } catch (IOException e) {
                if (canceled) MAIN.post(callback::paused);
                else MAIN.post(() -> callback.error(String.valueOf(e.getMessage())));
            }
        }, "spider-download").start();
    }

    public Download cancel() {
        canceled = true;
        Call c = call;
        if (c != null) c.cancel();
        return this;
    }

    public Download pause() {
        return cancel();
    }

    public long getSpeed() {
        return speed;
    }

    @Override
    public void close() {
        cancel();
    }

    private void write(Callback callback) throws IOException {
        call = OkHttp.client().newCall(request);
        try (Response response = call.execute()) {
            if (!response.isSuccessful()) throw new IOException("HTTP " + response.code());
            File parent = target.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException("无法创建目录 " + parent);
            long total = response.body().contentLength(), done = 0, start = System.currentTimeMillis();
            int last = -1;
            try (InputStream in = response.body().byteStream(); OutputStream out = new FileOutputStream(target)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    if (canceled) throw new IOException("Canceled");
                    out.write(buffer, 0, read);
                    done += read;
                    long elapsed = Math.max(1, System.currentTimeMillis() - start);
                    speed = done * 1000 / elapsed;
                    if (callback != null && total > 0) {
                        int percent = (int) (done * 100 / total);
                        if (percent != last) {
                            last = percent;
                            long d = done, s = speed;
                            MAIN.post(() -> {
                                callback.progress(percent);
                                callback.progress(total, d, s);
                            });
                        }
                    }
                }
            }
        }
    }

    public interface Callback {

        default void progress(long total, long downloaded, long speed) {
        }

        default void paused() {
        }

        default void progress(int progress) {
        }

        void error(String msg);

        void success(File file);
    }
}
