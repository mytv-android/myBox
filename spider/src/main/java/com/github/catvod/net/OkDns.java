package com.github.catvod.net;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import okhttp3.Dns;

/**
 * 爬虫 DNS：配置里的 {@code hosts}（{@code 域名=IP/域名}）优先，其余交给宿主 DNS（可能是 DoH）。
 * 与 FongMi {@code OkDns} 方法名一致；{@code setDoh} 不提供（DoH 由宿主客户端负责）。
 */
public class OkDns implements Dns {

    private final Map<String, String> map = new ConcurrentHashMap<>();
    private volatile Dns delegate = Dns.SYSTEM;

    public OkDns() {
    }

    void setDelegate(Dns dns) {
        delegate = dns == null ? Dns.SYSTEM : dns;
    }

    public void clear() {
        map.clear();
    }

    /** 每项 {@code host=target}；{@code *.example.com} 通配子域。 */
    public void addAll(List<String> hosts) {
        if (hosts == null) return;
        for (String host : hosts) {
            if (host == null || !host.contains("=")) continue;
            String[] splits = host.split("=", 2);
            String key = splits[0].trim(), value = splits[1].trim();
            if (!key.isEmpty() && !value.isEmpty()) map.put(key, value);
        }
    }

    @Override
    public List<InetAddress> lookup(String hostname) throws UnknownHostException {
        String target = find(hostname);
        if (target == null) return delegate.lookup(hostname);
        try {
            return Collections.singletonList(InetAddress.getByName(target));
        } catch (UnknownHostException e) {
            return new ArrayList<>(delegate.lookup(target));
        }
    }

    private String find(String hostname) {
        String exact = map.get(hostname);
        if (exact != null) return exact;
        for (Map.Entry<String, String> entry : map.entrySet()) {
            String key = entry.getKey();
            if (key.startsWith("*.") && hostname.endsWith(key.substring(1))) return entry.getValue();
        }
        return null;
    }
}
