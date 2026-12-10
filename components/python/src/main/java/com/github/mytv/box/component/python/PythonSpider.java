package com.github.mytv.box.component.python;

import android.content.Context;
import android.util.Base64;

import com.chaquo.python.PyObject;
import com.github.catvod.Proxy;
import com.github.catvod.crawler.Spider;
import com.google.gson.Gson;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * pyramid 源的 {@link Spider} 适配（规范 §7.13.9.4 的调用映射）。Python 侧返回 dict/list，{@code app.py} 统一
 * {@code json.dumps}；{@code playerContent} 的 {@code http://127.0.0.1:UndCover/proxy} 占位符换成真实代理地址
 * （§7.13.9.6）。
 */
final class PythonSpider extends Spider {

    private static final Gson GSON = new Gson();
    private static final String PLACEHOLDER = "http://127.0.0.1:UndCover/proxy";

    private final String key;
    private final PyObject app;
    private final PyObject spider;

    PythonSpider(String key, PyObject app, PyObject spider) {
        this.key = key;
        this.app = app;
        this.spider = spider;
    }

    @Override
    public void init(Context context, String extend) {
        // 已在 PythonComponent.create 里 init
    }

    @Override
    public String homeContent(boolean filter) {
        return text(app.callAttr("homeContent", spider, filter));
    }

    @Override
    public String homeVideoContent() {
        return text(app.callAttr("homeVideoContent", spider));
    }

    @Override
    public String categoryContent(String tid, String pg, boolean filter, HashMap<String, String> extend) {
        Map<String, String> ext = extend == null ? Collections.<String, String>emptyMap() : extend;
        return text(app.callAttr("categoryContent", spider, nz(tid), pg == null ? "1" : pg, filter, GSON.toJson(ext)));
    }

    @Override
    public String detailContent(List<String> ids) {
        List<String> list = ids == null ? Collections.<String>emptyList() : ids;
        return text(app.callAttr("detailContent", spider, GSON.toJson(list)));
    }

    @Override
    public String searchContent(String key, boolean quick) {
        return text(app.callAttr("searchContent", spider, nz(key), quick));
    }

    @Override
    public String searchContent(String key, boolean quick, String pg) {
        return text(app.callAttr("searchContentPage", spider, nz(key), quick, pg == null ? "1" : pg));
    }

    @Override
    public String playerContent(String flag, String id, List<String> vipFlags) {
        List<String> flags = vipFlags == null ? Collections.<String>emptyList() : vipFlags;
        return local(text(app.callAttr("playerContent", spider, nz(flag), nz(id), GSON.toJson(flags))));
    }

    @Override
    public String liveContent(String url) {
        return local(text(app.callAttr("liveContent", spider, nz(url))));
    }

    @Override
    public boolean isVideoFormat(String url) {
        PyObject result = app.callAttr("isVideoFormat", spider, nz(url));
        return result != null && result.toBoolean();
    }

    @Override
    public boolean manualVideoCheck() {
        PyObject result = app.callAttr("manualVideoCheck", spider);
        return result != null && result.toBoolean();
    }

    @Override
    public String action(String action) {
        PyObject result = app.callAttr("action", spider, nz(action));
        return result == null ? null : result.toString();
    }

    @Override
    public Object[] proxy(Map<String, String> params) {
        return proxyLocal(params);
    }

    /** {@code localProxy} 的 5 元组 {@code [status, mime, body, headers?, base64Flag?]} → {@code [status, mime, InputStream, headers]}。 */
    @Override
    public Object[] proxyLocal(Map<String, String> params) {
        Map<String, String> query = params == null ? Collections.<String, String>emptyMap() : params;
        PyObject result = app.callAttr("localProxy", spider, GSON.toJson(query));
        if (result == null) return null;
        List<PyObject> list = result.asList();
        if (list.size() < 3) return null;
        boolean base64 = list.size() > 4 && list.get(4) != null && list.get(4).toInt() == 1;
        Map<String, String> headers = null;
        if (list.size() > 3 && list.get(3) != null) {
            try {
                Map<String, String> map = new HashMap<>();
                for (Map.Entry<PyObject, PyObject> e : list.get(3).asMap().entrySet()) {
                    map.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                }
                headers = map;
            } catch (RuntimeException ignored) {
                headers = null;
            }
        }
        int status = list.get(0) == null ? 200 : list.get(0).toInt();
        String mime = list.get(1) == null ? "application/octet-stream" : list.get(1).toString();
        return new Object[]{status, mime, stream(list.get(2), base64), headers};
    }

    @Override
    public void destroy() {
        try {
            app.callAttr("destroy", spider);
        } catch (RuntimeException ignored) {
        }
    }

    private static InputStream stream(PyObject body, boolean base64) {
        if (body == null) return new ByteArrayInputStream(new byte[0]);
        if (body.type().toString().contains("bytes")) return new ByteArrayInputStream(body.toJava(byte[].class));
        String content = body.toString();
        if (!base64) return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
        int at = content.indexOf("base64,");
        if (at >= 0) content = content.substring(at + "base64,".length());
        return new ByteArrayInputStream(Base64.decode(content, Base64.DEFAULT));
    }

    private static String text(PyObject value) {
        return value == null ? "" : value.toString();
    }

    private static String nz(String value) {
        return value == null ? "" : value;
    }

    private static String local(String content) {
        return content.replace(PLACEHOLDER, Proxy.getUrl(true));
    }

    @Override
    public String toString() {
        return "PythonSpider(" + key + ")";
    }
}
