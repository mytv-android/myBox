package com.github.catvod;

import com.github.mytv.box.tvbox.LocalEndpoint;

/**
 * 本地代理地址（FongMi / M3 同名类，签名一致）。端口默认取 {@link LocalEndpoint#getPort()}，
 * 宿主切换 jar 时会把实际端口通过 {@link #set(int)} 注入（规范 §4.3.2.4）。
 */
public class Proxy {

    private static volatile int port = -1;

    public static void set(int port) {
        Proxy.port = port;
    }

    public static int getPort() {
        return port > 0 ? port : LocalEndpoint.INSTANCE.getPort();
    }

    /** {@code http://127.0.0.1:<port>/proxy}；{@code local = false} 用局域网地址。 */
    public static String getUrl(boolean local) {
        String host = local ? "127.0.0.1" : LocalEndpoint.INSTANCE.getLanHost();
        if (host == null || host.isEmpty()) host = "127.0.0.1";
        return "http://" + host + ":" + getPort() + "/proxy";
    }
}
