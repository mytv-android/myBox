package com.github.mytv.box.component.node;

import android.util.Log;

import com.github.mytv.box.spider.node.NodeEngine;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Node 组件的入口（宿主用 DexClassLoader 加载本 APK 后反射构造，按 {@link NodeEngine} 调用；
 * 构造参数 {@code (String apk, String libDir, String dataDir)} 是组件 compat 的一部分）。
 *
 * <p>流程：
 * <ol>
 *   <li>第一次 {@link #load} 时加载 libc++_shared / libnode / libmyboxnode，在后台线程跑
 *       {@code node host.js <controlPort>}（host.js 由宿主写进私有目录）；</li>
 *   <li>等宿主脚本的控制通道就绪（127.0.0.1，只在本机）；</li>
 *   <li>{@code POST /load {dir,port}} 让 Node 切到下载好的源并调用它导出的 start()，返回实际监听端口；</li>
 *   <li>{@link #unload()} 停掉当前源，Node 进程留给下一条源复用。</li>
 * </ol>
 *
 * <p>只用 Java 写：宿主经 R8 混淆，组件里若带 Kotlin 标准库会和宿主改名后的类撞名。
 */
public final class NodeComponent implements NodeEngine {

    private static final String TAG = "NodeComponent";

    private final File libDir;
    private final Object lock = new Object();

    private Thread thread;
    private int controlPort;

    public NodeComponent(String apkPath, String libDir, String dataDir) {
        this.libDir = new File(libDir);
        //noinspection ResultOfMethodCallIgnored
        new File(dataDir).mkdirs();
    }

    @Override
    public String load(File hostScript, File sourceDir, int preferredPort) {
        ensureStarted(hostScript);
        int port = postLoad(sourceDir, preferredPort);
        return "http://127.0.0.1:" + port;
    }

    @Override
    public void unload() {
        int port;
        synchronized (lock) {
            port = controlPort;
        }
        if (port <= 0) return;
        try {
            request(port, "POST", "/stop", "{}", 2_000, 10_000);
        } catch (Exception e) {
            Log.w(TAG, "停止 Node 源失败：" + e.getMessage());
        }
    }

    private void ensureStarted(File hostScript) {
        synchronized (lock) {
            if (thread != null) {
                if (thread.isAlive()) return;
                throw new IllegalStateException("Node 运行时已退出，请重启 myBox 后再试");
            }
            NodeJni.load(libDir);
            int port = freePort();
            final File logFile = new File(hostScript.getParentFile(), "host.log");
            Log.i(TAG, "starting node: " + hostScript + " control=" + port + " log=" + logFile);
            thread = new Thread(() -> {
                try {
                    int code = NodeJni.start(new String[]{"node", hostScript.getAbsolutePath(), String.valueOf(port), "9988", logFile.getAbsolutePath()});
                    Log.i(TAG, "node exited with " + code);
                } catch (Throwable t) {
                    Log.e(TAG, "Node 运行时退出", t);
                }
            }, "mybox-node");
            thread.setDaemon(true);
            thread.start();
            controlPort = port;
            long deadline = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < deadline) {
                if (health(port)) return;
                try {
                    Thread.sleep(200);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            thread = null;
            controlPort = 0;
            throw new IllegalStateException("Node 运行时启动超时（组件可能与本机 ABI 不匹配）");
        }
    }

    private boolean health(int port) {
        try {
            return request(port, "GET", "/health", null, 500, 800).code == 200;
        } catch (IOException e) {
            return false;
        }
    }

    private int postLoad(File sourceDir, int preferredPort) {
        String payload;
        try {
            JSONObject body = new JSONObject();
            body.put("dir", sourceDir.getAbsolutePath());
            body.put("port", preferredPort);
            payload = body.toString();
        } catch (Exception e) {
            throw new IllegalStateException("Node 源参数有误：" + e.getMessage(), e);
        }
        int port;
        synchronized (lock) {
            port = controlPort;
        }
        Response response;
        try {
            response = request(port, "POST", "/load", payload, 2_000, 90_000);
        } catch (IOException e) {
            throw new IllegalStateException("Node 控制通道失败：" + e.getMessage(), e);
        }
        if (response.code >= 400) {
            String error = response.body;
            try {
                error = new JSONObject(response.body).optString("error", response.body);
            } catch (Exception ignored) {
                // 不是 JSON：原样用
            }
            throw new IllegalStateException("Node 源启动失败：" + error);
        }
        try {
            JSONObject json = new JSONObject(response.body);
            if (!json.optBoolean("ok", false)) {
                throw new IllegalStateException(json.optString("error", "Node 源没有启动"));
            }
            return json.getInt("port");
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Node 源返回异常：" + response.body, e);
        }
    }

    /**
     * 控制通道的极简 HTTP 客户端：直接走 Socket，绕开 Android 9+ 对 127.0.0.1 明文请求的拦截
     * （组件 APK 的 manifest 没有网络安全性配置，用 URLConnection 会被 Cleartext 策略挡掉）。
     */
    private static Response request(int port, String method, String path, String payload, int connectMs, int readMs) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), connectMs);
            socket.setSoTimeout(readMs);
            byte[] body = payload == null ? new byte[0] : payload.getBytes(StandardCharsets.UTF_8);
            String head = method + " " + path + " HTTP/1.1\r\n"
                    + "Host: 127.0.0.1:" + port + "\r\n"
                    + "Connection: close\r\n"
                    + (body.length > 0 ? "Content-Type: application/json; charset=utf-8\r\nContent-Length: " + body.length + "\r\n" : "")
                    + "\r\n";
            OutputStream out = socket.getOutputStream();
            out.write(head.getBytes(StandardCharsets.US_ASCII));
            if (body.length > 0) out.write(body);
            out.flush();

            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            InputStream in = socket.getInputStream();
            byte[] chunk = new byte[8 * 1024];
            int n;
            while ((n = in.read(chunk)) >= 0) buffer.write(chunk, 0, n);
            String raw = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
            int split = raw.indexOf("\r\n\r\n");
            String header = split >= 0 ? raw.substring(0, split) : raw;
            String responseBody = split >= 0 ? raw.substring(split + 4) : "";
            int code = 0;
            String[] status = header.split("\r\n", 2)[0].split(" ");
            if (status.length >= 2) {
                try {
                    code = Integer.parseInt(status[1]);
                } catch (NumberFormatException ignored) {
                    // 状态行异常时按 0 处理
                }
            }
            return new Response(code, responseBody);
        }
    }

    private static final class Response {
        final int code;
        final String body;

        Response(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        } catch (IOException e) {
            return 0;
        }
    }
}
