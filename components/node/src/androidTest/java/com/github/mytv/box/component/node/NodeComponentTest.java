package com.github.mytv.box.component.node;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Node 组件的端到端检查：真的加载 libnode、起 Node、加载一条假源（同一份 host.js），
 * 再访问源暴露的 /config 与一个爬虫接口。组件当普通应用装上时原生库在 nativeLibraryDir，
 * app 里则是下载后从私有目录加载，两种路径的核心逻辑一致。
 */
@RunWith(AndroidJUnit4.class)
public class NodeComponentTest {

    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test
    public void startsNodeSourceAndServesConfig() throws Exception {
        File host = new File(context.getFilesDir(), "node-test/host.js");
        //noinspection ResultOfMethodCallIgnored
        host.getParentFile().mkdirs();
        // host.js 在测试 APK 的 assets 里（app 里则来自宿主 APK 的 assets）
        Context test = InstrumentationRegistry.getInstrumentation().getContext();
        try (InputStream input = test.getAssets().open("host.js")) {
            write(input, host);
        }

        File sourceDir = new File(context.getFilesDir(), "node-test/source");
        //noinspection ResultOfMethodCallIgnored
        sourceDir.mkdirs();
        write(new java.io.ByteArrayInputStream(SOURCE.getBytes(StandardCharsets.UTF_8)), new File(sourceDir, "index.js"));

        NodeComponent component = new NodeComponent(
                context.getApplicationInfo().sourceDir,
                context.getApplicationInfo().nativeLibraryDir,
                new File(context.getFilesDir(), "node-test/data").getAbsolutePath());

        String base = component.load(host, sourceDir, 23155);
        try {
            assertTrue(base, base.startsWith("http://127.0.0.1:"));
            String config = get(base + "/config");
            assertTrue(config, config.contains("\"sites\"") && config.contains("demo"));

            String search = post(base + "/spider/demo/3/search", "{\"wd\":\"hello\",\"page\":1}");
            assertTrue(search, search.contains("Hello"));
        } finally {
            component.unload();
        }
    }

    private static void write(InputStream input, File target) throws Exception {
        try (InputStream in = input; OutputStream out = new java.io.FileOutputStream(target)) {
            byte[] buffer = new byte[8 * 1024];
            int n;
            while ((n = in.read(buffer)) >= 0) out.write(buffer, 0, n);
        }
    }

    private static String get(String url) throws Exception {
        return call(url, null);
    }

    private static String post(String url, String body) throws Exception {
        return call(url, body);
    }

    private static String call(String url, String body) throws Exception {
        // 模拟器/设备常配了 HTTP 代理，回环地址必须直连
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(java.net.Proxy.NO_PROXY);
        try {
            c.setConnectTimeout(5_000);
            c.setReadTimeout(30_000);
            if (body != null) {
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                c.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(bytes);
                }
            }
            assertEquals(200, c.getResponseCode());
            return read(c.getInputStream());
        } finally {
            c.disconnect();
        }
    }

    private static String read(InputStream input) throws Exception {
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8 * 1024];
            int n;
            while ((n = in.read(buffer)) >= 0) out.write(buffer, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static final String SOURCE =
            "const http = require('http');\n" +
            "let server = null;\n" +
            "module.exports = {\n" +
            "  async start() {\n" +
            "    server = http.createServer((req, res) => {\n" +
            "      let body = '';\n" +
            "      req.on('data', c => body += c);\n" +
            "      req.on('end', () => {\n" +
            "        res.setHeader('content-type', 'application/json');\n" +
            "        if (req.url === '/config') {\n" +
            "          res.end(JSON.stringify({video:{sites:[{key:'demo',name:'Demo',type:3,api:'/spider/demo/3'}]}}));\n" +
            "        } else if (req.url === '/spider/demo/3/search') {\n" +
            "          res.end(JSON.stringify({page:1,pagecount:1,list:[{vod_id:'1',vod_name:'Hello'}]}));\n" +
            "        } else {\n" +
            "          res.end('{}');\n" +
            "        }\n" +
            "      });\n" +
            "    });\n" +
            "    await new Promise(r => server.listen(Number(process.env.PORT), process.env.HOST, r));\n" +
            "    return server.address();\n" +
            "  },\n" +
            "  async stop() { if (server) { await new Promise(r => server.close(r)); server = null; } },\n" +
            "};\n";
}
