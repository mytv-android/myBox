package com.github.catvod.net;

import com.google.gson.JsonObject;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * WebSocket 长连接（{@link Net#connect}）。接口与事件结构对齐 FongMi/TV
 * {@code catvod/.../net/NetSocket.java}（GPL-3.0）；精简实现：不做自动重连与空闲超时。
 * 事件类型：open / message / close / error。
 */
public final class NetSocket implements AutoCloseable {

    public interface Listener {
        void accept(NetSocket socket, Event event);
    }

    private final Listener listener;
    private volatile WebSocket socket;
    private volatile boolean closed;

    NetSocket(Listener listener) {
        this.listener = listener;
    }

    void start(OkHttpClient client, Request request) {
        socket = client.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket ws, Response response) {
                emit(new Event("open", null, response.code(), null, null));
            }

            @Override
            public void onMessage(WebSocket ws, String text) {
                emit(new Event("message", text, 0, null, null));
            }

            @Override
            public void onMessage(WebSocket ws, ByteString bytes) {
                emit(new Event("message", bytes.toByteArray(), 0, null, null));
            }

            @Override
            public void onClosing(WebSocket ws, int code, String reason) {
                ws.close(code, reason);
            }

            @Override
            public void onClosed(WebSocket ws, int code, String reason) {
                closed = true;
                emit(new Event("close", null, code, reason, null));
            }

            @Override
            public void onFailure(WebSocket ws, Throwable error, Response response) {
                closed = true;
                emit(new Event("error", null, response == null ? 0 : response.code(), null, String.valueOf(error.getMessage())));
            }
        });
    }

    private void emit(Event event) {
        try {
            listener.accept(this, event);
        } catch (Throwable ignored) {
            // 监听器异常不影响连接
        }
    }

    public boolean send(String text) {
        WebSocket ws = socket;
        return !closed && ws != null && text != null && ws.send(text);
    }

    public boolean send(byte[] bytes) {
        WebSocket ws = socket;
        return !closed && ws != null && bytes != null && ws.send(ByteString.of(bytes));
    }

    @Override
    public void close() {
        WebSocket ws = socket;
        if (ws != null && !closed) ws.close(1000, null);
        closed = true;
    }

    public void cancel() {
        WebSocket ws = socket;
        if (ws != null) ws.cancel();
        closed = true;
    }

    public static final class Event {
        public final String type;
        public final Object content;
        public final boolean binary;
        public final int code;
        public final String reason;
        public final String error;

        Event(String type, Object content, int code, String reason, String error) {
            this.type = type;
            this.content = content;
            this.binary = content instanceof byte[];
            this.code = code;
            this.reason = reason;
            this.error = error;
        }

        public Object[] parts() {
            JsonObject metadata = new JsonObject();
            metadata.addProperty("type", type);
            if (type.equals("message")) metadata.addProperty("binary", binary);
            if (type.equals("open") || type.equals("close")) metadata.addProperty("code", code);
            if (reason != null) metadata.addProperty("reason", reason);
            if (error != null) metadata.addProperty("error", error);
            return new Object[]{metadata.toString(), content};
        }
    }
}
