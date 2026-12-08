package com.github.catvod.net;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.annotations.SerializedName;

import java.util.HashMap;
import java.util.Map;

/**
 * {@link Net} 的请求选项（JSON）。字段与取值规则移植自 FongMi/TV
 * {@code catvod/src/main/java/com/github/catvod/net/NetOptions.java}（GPL-3.0）。
 * <p>
 * {@code buffer}：0 文本、1 字节数组、2 base64、3 字节数组；{@code redirect}：1 跟随（默认）；
 * {@code timeout}：毫秒（默认 10000）；{@code postType}：json（默认）/ form / form-data / raw。
 */
public class NetOptions {

    private static final Gson GSON = new Gson();

    @SerializedName("buffer")
    private JsonElement buffer;
    @SerializedName("redirect")
    private Integer redirect;
    @SerializedName("timeout")
    private Integer timeout;
    @SerializedName("callTimeout")
    private Integer callTimeout;
    @SerializedName("postType")
    private String postType;
    @SerializedName("method")
    private String method;
    @SerializedName("body")
    private JsonElement body;
    @SerializedName("data")
    private JsonElement data;
    @SerializedName("headers")
    private JsonElement headers;
    @SerializedName("params")
    private JsonElement params;
    @SerializedName("cookie")
    private Boolean cookie;
    @SerializedName("ping")
    private Integer ping;
    @SerializedName("idle")
    private Integer idle;
    @SerializedName("reconnect")
    private Boolean reconnect;
    @SerializedName("maxBytes")
    private Long maxBytes;
    @SerializedName("size")
    private Long size;
    @SerializedName("threads")
    private Integer threads;

    public static NetOptions from(String json) {
        NetOptions options = null;
        if (json != null && !json.trim().isEmpty()) {
            try {
                options = GSON.fromJson(json, NetOptions.class);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("Invalid request options", e);
            }
        }
        return options == null ? new NetOptions() : options;
    }

    static NetOptions text(String method, String body, Map<String, String> headers, int timeout) {
        NetOptions options = new NetOptions();
        JsonObject values = headers == null ? new JsonObject() : GSON.toJsonTree(headers).getAsJsonObject();
        if (method.equals("POST") && values.keySet().stream().noneMatch(key -> key.equalsIgnoreCase("Content-Type"))) values.addProperty("Content-Type", "application/json; charset=utf-8");
        options.method = method;
        options.body = body == null ? null : new JsonPrimitive(body);
        options.headers = values;
        options.timeout = timeout;
        return options;
    }

    public long getMaxBytes() {
        if (maxBytes != null && maxBytes <= 0) throw new IllegalArgumentException("Invalid download size limit");
        return maxBytes == null ? Long.MAX_VALUE : maxBytes;
    }

    public long getSize() {
        if (size != null && size <= 0) throw new IllegalArgumentException("Invalid download size");
        return size == null ? -1 : size;
    }

    public int getThreads() {
        if (threads != null && (threads < 0 || threads > 4)) throw new IllegalArgumentException("Invalid download threads");
        return threads == null ? 0 : threads;
    }

    public int getBuffer() {
        if (buffer == null || buffer.isJsonNull()) return 0;
        try {
            int value = buffer.getAsInt();
            if (value < 0 || value > 3) throw new IllegalArgumentException("Buffer must be an integer from 0 to 3");
            return value;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Buffer must be an integer from 0 to 3", e);
        }
    }

    public int getRedirect() {
        return redirect == null ? 1 : redirect;
    }

    public int getTimeout() {
        return timeout == null ? 10000 : timeout;
    }

    public int getCallTimeout() {
        if (callTimeout != null && callTimeout < 0) throw new IllegalArgumentException("callTimeout must not be negative");
        return callTimeout == null ? 0 : callTimeout;
    }

    public int getPing() {
        return ping == null || ping < 0 ? 0 : ping;
    }

    public int getIdle() {
        return idle == null || idle < 0 ? 0 : idle;
    }

    public boolean isReconnect() {
        return Boolean.TRUE.equals(reconnect);
    }

    public String getPostType() {
        return postType == null || postType.isEmpty() ? "json" : postType;
    }

    public String getMethod() {
        return method == null || method.isEmpty() ? "get" : method;
    }

    public String getBody() {
        if (body == null || body.isJsonNull()) return null;
        return body.isJsonPrimitive() ? body.getAsString() : body.toString();
    }

    public JsonElement getData() {
        return data;
    }

    public JsonElement getParams() {
        return params;
    }

    public boolean isRedirect() {
        return getRedirect() == 1;
    }

    public boolean isCookie() {
        return Boolean.TRUE.equals(cookie);
    }

    public Map<String, String> getHeader() {
        return toMap(headers);
    }

    static Map<String, String> toMap(JsonElement element) {
        Map<String, String> values = new HashMap<>();
        JsonObject object;
        try {
            if (element != null && element.isJsonPrimitive()) element = JsonParser.parseString(element.getAsString());
            object = element.getAsJsonObject();
        } catch (RuntimeException e) {
            return values;
        }
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            JsonElement value = entry.getValue();
            if (value == null || value.isJsonNull()) continue;
            values.put(entry.getKey(), value.isJsonPrimitive() ? value.getAsString().trim() : value.toString());
        }
        return values;
    }

    public String getCharset() {
        for (Map.Entry<String, String> entry : getHeader().entrySet()) {
            if (!entry.getKey().equalsIgnoreCase("Content-Type")) continue;
            for (String part : entry.getValue().split(";")) {
                String text = part.trim();
                if (text.toLowerCase().startsWith("charset=")) return text.substring(8).replace("\"", "");
            }
        }
        return "UTF-8";
    }
}
