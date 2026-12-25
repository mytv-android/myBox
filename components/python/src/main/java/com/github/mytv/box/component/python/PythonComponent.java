package com.github.mytv.box.component.python;

import android.content.Context;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;
import com.github.catvod.Runtime;
import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.net.OkHttp;
import com.github.mytv.box.spider.py.PythonEngine;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import okhttp3.Request;
import okhttp3.Response;

/**
 * Python 组件的入口（宿主用 DexClassLoader 加载本 APK 后反射构造，按 {@link PythonEngine} 调用；
 * 构造参数 {@code (Context, String apk, String libDir, String dataDir)} 是组件接口 {@code api1} 的一部分）。
 *
 * <p>加载流程对齐 TVBoxOS-M3 {@code PythonSpider.init}（AGPL-3.0），模块解析对齐 FongMi/TV 新版 Python 运行时：
 * <ol>
 *   <li>{@code Python.start(AndroidPlatform)}（进程内一次），取 {@code app.py} 模块；</li>
 *   <li>用宿主 OkHttp 下载插件到 {@code <cacheDir>/py/<名字>.py}（失败沿用旧缓存；{@code file://} 直接用本地文件）；</li>
 *   <li>{@code loadFromDisk} 在独立模块运行时里加载入口脚本并实例化 Spider（单例），写入 {@code siteKey}；</li>
 *   <li>{@code init(ext)}：{@code getDependence()} / {@code import} / {@code loadModule} 的模块按「相对源地址」加载，
 *       普通模块不要求 Spider 类，只有导出 Spider 的依赖才实例化传进 {@code init}；</li>
 *   <li>ext 为空时取插件 URL 查询串里的 {@code extend}（规范 §7.13.3）。</li>
 * </ol>
 *
 * <p>本组件只用 Java 写：宿主经 R8 混淆，组件里若带 Kotlin 标准库会和宿主改名后的类撞名；
 * 宿主 API（catvod、OkHttp、Gson）都是 compileOnly，运行时由父 ClassLoader 提供。
 */
public final class PythonComponent implements PythonEngine {

    private static final long DOWNLOAD_TIMEOUT_MS = 20_000L;
    private static PyObject module;

    private final Context host;
    private final PluginContext plugin;

    public PythonComponent(Context host, String apkPath, String libDir, String dataDir) {
        this.host = host.getApplicationContext() == null ? host : host.getApplicationContext();
        this.plugin = new PluginContext(this.host, apkPath, libDir, new File(dataDir));
    }

    @Override
    public Spider create(Context context, String siteKey, String api, String ext) {
        PyObject app = app();
        File dir = new File(host.getCacheDir(), "py");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        String path = fetch(api, dir);
        // SAF 只能经授权文档读到的本机文件，LocalPyScripts 会先复制到缓存；__mybox_src 保留原地址，
        // 供同目录模块（import / getDependence / loadModule）按原始地址解析。
        String source = queryParam(api, "__mybox_src");
        if (source == null || source.isEmpty()) source = api;
        app.callAttr("registerPlugin", path, api);
        PyObject spider = app.callAttr("loadFromDisk", path, source, siteKey);
        if (spider == null) throw new IllegalStateException("Python 爬虫里没有 Spider 类");
        try {
            spider.put("siteKey", PyObject.fromJava(siteKey));
        } catch (RuntimeException ignored) {
        }
        String extInfo = ext == null || ext.isEmpty() ? queryParam(api, "extend") : ext;
        try {
            app.callAttr("init", spider, extInfo);
        } catch (RuntimeException | Error e) {
            try {
                app.callAttr("destroy", spider);
            } catch (RuntimeException | Error ignored) {
            }
            throw e;
        }
        return new PythonSpider(siteKey, app, spider);
    }

    /** 进程内唯一的 Python 运行时与 {@code app.py} 模块。 */
    private synchronized PyObject app() {
        if (module != null) return module;
        if (Runtime.contextOrNull() == null) Runtime.set(host);
        if (!Python.isStarted()) Python.start(new AndroidPlatform(plugin));
        module = Python.getInstance().getModule("app");
        return module;
    }

    /** 下载（或定位）插件文件，返回本地路径。 */
    private String fetch(String url, File dir) {
        if (url.startsWith("file://")) {
            String raw = before(url.substring("file://".length()), '?');
            File base = host.getExternalFilesDir(null);
            File file = raw.startsWith("/") ? new File(raw) : new File(base == null ? host.getFilesDir() : base, raw);
            if (!file.isFile()) throw new IllegalStateException("找不到本地 Python 爬虫：" + file.getPath());
            return file.getAbsolutePath();
        }
        File target = new File(dir, pluginName(url) + ".py");
        try {
            Request request = new Request.Builder().url(url).header("User-Agent", "okhttp/3.12.13").build();
            try (Response res = OkHttp.client(true, DOWNLOAD_TIMEOUT_MS).newCall(request).execute()) {
                if (!res.isSuccessful()) throw new IOException("HTTP " + res.code());
                byte[] bytes = res.body().bytes();
                String head = new String(bytes, 0, Math.min(bytes.length, 64), StandardCharsets.UTF_8).trim();
                if (bytes.length == 0 || head.startsWith("<")) throw new IOException("返回的不是 Python 源码");
                File tmp = new File(dir, target.getName() + ".tmp");
                try (OutputStream out = new FileOutputStream(tmp)) {
                    out.write(bytes);
                }
                if (!tmp.renameTo(target)) {
                    //noinspection ResultOfMethodCallIgnored
                    target.delete();
                    if (!tmp.renameTo(target)) throw new IOException("无法写入 " + target.getPath());
                }
            }
        } catch (Exception e) {
            if (target.isFile() && target.length() > 0) {
                SpiderDebug.log("Python 插件下载失败，沿用缓存：" + url + "（" + e.getMessage() + "）");
            } else {
                String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                throw new IllegalStateException("Python 爬虫下载失败：" + reason, e);
            }
        }
        return target.getAbsolutePath();
    }

    static String pluginName(String url) {
        String path = before(url, '?');
        String name = path.substring(path.lastIndexOf('/') + 1);
        int dot = name.indexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }

    static String queryParam(String url, String name) {
        int q = url.indexOf('?');
        if (q < 0 || q == url.length() - 1) return "";
        for (String part : url.substring(q + 1).split("&")) {
            int eq = part.indexOf('=');
            String k = eq < 0 ? part : part.substring(0, eq);
            if (!k.equals(name)) continue;
            try {
                return URLDecoder.decode(eq < 0 ? "" : part.substring(eq + 1), "UTF-8");
            } catch (Exception e) {
                return "";
            }
        }
        return "";
    }

    private static String before(String text, char c) {
        int i = text.indexOf(c);
        return i < 0 ? text : text.substring(0, i);
    }
}
