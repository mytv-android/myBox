package com.github.catvod.net;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import javax.net.ssl.SSLException;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Cookie;
import okhttp3.FormBody;
import okhttp3.Headers;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.ByteString;

/**
 * FongMi 新版 SDK 的爬虫网络 API（{@code spider.net}）。公开方法签名对齐 FongMi/TV
 * {@code catvod/src/main/java/com/github/catvod/net/Net.java}（GPL-3.0），实现是精简重写：
 * <ul>
 * <li>缓存（{@link #cached} / {@link #peek} / {@link #refresh}）只在进程内，按站点隔离，支持 {@code {"ttl":毫秒}}；</li>
 * <li>{@link #ws} / {@link #wsParts} 一次性 WebSocket 交换不支持（返回失败结果）；长连接 {@link #connect} 支持；</li>
 * <li>没有 FongMi 的请求追踪（NetTrace）与持久化 Cookie 存储，Cookie 只在本实例 / 会话内有效。</li>
 * </ul>
 */
public final class Net implements AutoCloseable {

    private static final int TEXT_TIMEOUT = 15000;
    private static final Gson GSON = new Gson();
    private static final Map<String, Map<String, CacheEntry>> CACHES = new ConcurrentHashMap<>();

    public interface Cookies {

        String getCookie(String url);

        boolean setCookie(String url, String cookie);
    }

    public interface Mapper<T, R> {
        R apply(T item, int index) throws Exception;
    }

    private final Cookies cookies;
    private final Map<String, CacheEntry> cache;
    private final Set<Call> calls = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Set<AutoCloseable> children = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private volatile boolean closed;

    public Net() {
        this(null);
    }

    public Net(Cookies cookies) {
        this(cookies, null);
    }

    public Net(Cookies cookies, String siteKey) {
        this.cookies = cookies == null ? new SessionCookies() : cookies;
        this.cache = siteKey == null || siteKey.isEmpty() ? new ConcurrentHashMap<>() : CACHES.computeIfAbsent(siteKey, k -> new ConcurrentHashMap<>());
    }

    /** 独立 Cookie 的子会话；随本实例一起关闭。 */
    public Net session() {
        checkOpen();
        Net child = new Net(new SessionCookies());
        children.add(child);
        return child;
    }

    public String getCookie(String url) {
        return cookies.getCookie(url);
    }

    public boolean setCookie(String url, String value) {
        return cookies.setCookie(url, value);
    }

    public void sleep(long milliseconds) throws InterruptedIOException {
        try {
            Thread.sleep(Math.max(0, milliseconds));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Canceled");
        }
    }

    // ---- 缓存 ----

    public String cached(String key, String options, Callable<String> loader) throws Exception {
        String value = peek(key);
        if (value != null) return value;
        value = loader.call();
        if (value != null) cache.put(key, new CacheEntry(value, ttl(options)));
        return value;
    }

    public CompletableFuture<String> cachedAsync(String key, String options, java.util.function.Supplier<CompletableFuture<String>> loader) {
        String value = peek(key);
        if (value != null) return CompletableFuture.completedFuture(value);
        return loader.get().thenApply(result -> {
            if (result != null) cache.put(key, new CacheEntry(result, ttl(options)));
            return result;
        });
    }

    public String peek(String key) {
        CacheEntry entry = key == null ? null : cache.get(key);
        if (entry == null) return null;
        if (entry.expired()) {
            cache.remove(key);
            return null;
        }
        return entry.value;
    }

    public void refresh(String key, String options, Callable<String> loader) {
        CompletableFuture.runAsync(() -> {
            try {
                String value = loader.call();
                if (value != null) cache.put(key, new CacheEntry(value, ttl(options)));
            } catch (Exception ignored) {
            }
        });
    }

    public void clearCache(String key) {
        if (key != null) cache.remove(key);
    }

    public boolean invalidateCache(String key, String expected) {
        CacheEntry entry = cache.get(key);
        if (entry == null || expected != null && !expected.equals(entry.value)) return false;
        return cache.remove(key, entry);
    }

    public void clearCache() {
        cache.clear();
    }

    // ---- 文本请求 ----

    public String json(String url, String options) {
        String text = jsonText(url, options);
        JsonParser.parseString(text);
        return text;
    }

    public String jsonText(String url, String options) {
        NetOptions request = NetOptions.from(options);
        if (request.getBuffer() != 0) throw new IllegalArgumentException("JSON requests require text content");
        Result result = request(url, request);
        if (result.error != null) throw new IllegalStateException(result.error);
        int code = (Integer) result.code;
        if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
        return result.text(request);
    }

    /** {@code {code, headers, content[, error]}} 的 JSON 文本（失败不抛异常）。 */
    public String req(String url, String json) {
        NetOptions options = new NetOptions();
        try {
            options = NetOptions.from(json);
            return request(url, options).json(options);
        } catch (Exception e) {
            return Result.failure(e).json(options);
        }
    }

    public String get(String url) {
        return get(url, (Map<String, String>) null);
    }

    public String get(String url, Map<String, String> headers) {
        return text(url, NetOptions.text("GET", null, headers, TEXT_TIMEOUT));
    }

    public String get(String url, int timeout) {
        return text(url, NetOptions.text("GET", null, null, timeout));
    }

    public String post(String url, String json) {
        return post(url, json, null);
    }

    public String post(String url, String json, Map<String, String> headers) {
        return text(url, NetOptions.text("POST", json, headers, TEXT_TIMEOUT));
    }

    private String text(String url, NetOptions options) {
        Result result = request(url, options);
        if (result.error != null) throw new IllegalStateException(result.error);
        return result.text(options);
    }

    public String ws(String url, String json) {
        return Result.failure("UnsupportedOperationException: 当前客户端不支持一次性 WebSocket 请求").json(new NetOptions());
    }

    public Object[] reqParts(String url, String json) {
        NetOptions options = new NetOptions();
        try {
            options = NetOptions.from(json);
            return request(url, options).parts(options);
        } catch (Exception e) {
            return Result.failure(e).parts(options);
        }
    }

    public Object[] wsParts(String url, String json) {
        return Result.failure("UnsupportedOperationException: 当前客户端不支持一次性 WebSocket 请求").parts(new NetOptions());
    }

    public Result request(String url, NetOptions options) {
        try {
            return requestAsync(url, options).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.failure(e);
        } catch (ExecutionException e) {
            return Result.failure(e.getCause());
        }
    }

    public void enqueue(String url, NetOptions options, Consumer<Result> complete) {
        requestAsync(url, options).thenAccept(complete);
    }

    public CompletableFuture<Result> requestAsync(String url, NetOptions options) {
        CompletableFuture<Result> future = new CompletableFuture<>();
        Call call;
        try {
            checkOpen();
            call = newCall(url, options);
        } catch (Exception e) {
            future.complete(Result.failure(e));
            return future;
        }
        calls.add(call);
        future.whenComplete((value, error) -> {
            if (future.isCancelled()) call.cancel();
        });
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call c, IOException e) {
                calls.remove(c);
                future.complete(Result.failure(e));
            }

            @Override
            public void onResponse(Call c, Response response) {
                calls.remove(c);
                try (Response res = response) {
                    storeCookies(options, res);
                    future.complete(Result.success(res.code(), res.headers(), res.body().bytes(), true));
                } catch (Exception e) {
                    future.complete(Result.failure(e));
                }
            }
        });
        return future;
    }

    public CompletableFuture<StreamResult> requestStreamAsync(String url, NetOptions options) {
        CompletableFuture<StreamResult> future = new CompletableFuture<>();
        Call call;
        try {
            checkOpen();
            call = newCall(url, options);
        } catch (Exception e) {
            future.completeExceptionally(e);
            return future;
        }
        calls.add(call);
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call c, IOException e) {
                calls.remove(c);
                future.completeExceptionally(e);
            }

            @Override
            public void onResponse(Call c, Response response) {
                calls.remove(c);
                storeCookies(options, response);
                StreamResult stream = new StreamResult(response);
                children.add(stream);
                if (!future.complete(stream)) stream.close();
            }
        });
        return future;
    }

    // ---- 并发 ----

    public <T, R> List<R> map(List<T> items, Mapper<T, R> mapper) throws Exception {
        return map(items, mapper, 4);
    }

    public <T, R> List<R> map(List<T> items, Mapper<T, R> mapper, int limit) throws Exception {
        if (items == null || mapper == null || limit < 1) throw new IllegalArgumentException("Invalid map options");
        checkOpen();
        if (items.isEmpty()) return new ArrayList<>();
        ExecutorService executor = Executors.newFixedThreadPool(Math.min(limit, items.size()));
        try {
            List<Future<R>> futures = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                final int index = i;
                futures.add(executor.submit(() -> mapper.apply(items.get(index), index)));
            }
            List<R> results = new ArrayList<>();
            for (Future<R> future : futures) {
                try {
                    results.add(future.get());
                } catch (ExecutionException e) {
                    if (e.getCause() instanceof Exception) throw (Exception) e.getCause();
                    throw new IllegalStateException(e.getCause());
                }
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    public Result[] batch(String requests) throws IOException {
        return batch(requests, 4);
    }

    public Result[] batch(String requests, int limit) throws IOException {
        return batch(JsonParser.parseString(requests).getAsJsonArray(), limit);
    }

    private Result[] batch(JsonArray requests, int limit) throws IOException {
        if (limit < 1) throw new IllegalArgumentException("Batch limit must be positive");
        try {
            List<Result> results = map(requests.asList(), (value, index) -> {
                JsonObject item = value.getAsJsonObject();
                JsonElement options = item.get("options");
                return request(item.get("url").getAsString(), NetOptions.from(options == null || options.isJsonNull() ? null : options.toString()));
            }, limit);
            return results.toArray(new Result[0]);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    public Object[][] batchParts(String requests, int limit) throws IOException {
        JsonArray items = JsonParser.parseString(requests).getAsJsonArray();
        Result[] results = batch(items, limit);
        Object[][] parts = new Object[results.length][];
        for (int i = 0; i < parts.length; i++) {
            JsonElement options = items.get(i).getAsJsonObject().get("options");
            parts[i] = results[i].parts(NetOptions.from(options == null || options.isJsonNull() ? null : options.toString()));
        }
        return parts;
    }

    // ---- 下载 / 长连接 ----

    public void download(String url, String json, File file) throws IOException {
        NetOptions options = NetOptions.from(json);
        Call call = newCall(url, options);
        calls.add(call);
        try (Response response = call.execute()) {
            if (!response.isSuccessful()) throw new IOException("HTTP " + response.code());
            File parent = file.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException("无法创建目录 " + parent);
            File temp = new File(file.getPath() + ".part");
            long max = options.getMaxBytes(), total = 0;
            try (InputStream in = response.body().byteStream(); OutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > max) throw new IOException("Download exceeds size limit");
                    out.write(buffer, 0, read);
                }
            }
            if (file.exists() && !file.delete()) throw new IOException("无法覆盖 " + file);
            if (!temp.renameTo(file)) throw new IOException("无法写入 " + file);
        } finally {
            calls.remove(call);
        }
    }

    public CompletableFuture<String> downloadAsync(String url, String json, File file) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                download(url, json, file);
                return file.getAbsolutePath();
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
    }

    public NetSocket connect(String url, String json, NetSocket.Listener listener) throws IOException {
        if (listener == null) throw new IllegalArgumentException("WebSocket requires a listener");
        checkOpen();
        NetOptions options = NetOptions.from(json);
        OkHttpClient client = OkHttp.client(options.isRedirect(), options.getTimeout()).newBuilder()
                .pingInterval(options.getPing(), TimeUnit.MILLISECONDS).build();
        Request request = new Request.Builder().url(url).headers(OkHttp.headers(options.getHeader())).build();
        NetSocket socket = new NetSocket(listener);
        children.add(socket);
        socket.start(client, request);
        return socket;
    }

    @Override
    public void close() {
        closed = true;
        for (Call call : new ArrayList<>(calls)) call.cancel();
        calls.clear();
        for (AutoCloseable child : new ArrayList<>(children)) {
            try {
                child.close();
            } catch (Exception ignored) {
            }
        }
        children.clear();
    }

    // ------------------------------------------------------------------------------------------

    private void checkOpen() {
        if (closed) throw new IllegalStateException("Network owner closed");
    }

    private Call newCall(String url, NetOptions options) {
        HttpUrl parsed = HttpUrl.get(url);
        HttpUrl.Builder builder = parsed.newBuilder();
        Map<String, String> params = NetOptions.toMap(options.getParams());
        for (Map.Entry<String, String> entry : params.entrySet()) builder.addQueryParameter(entry.getKey(), entry.getValue());
        Map<String, String> headers = options.getHeader();
        Request.Builder request = new Request.Builder().url(builder.build()).headers(OkHttp.headers(headers));
        if (options.isCookie() && headers.keySet().stream().noneMatch(k -> k.equalsIgnoreCase("Cookie"))) {
            String cookie = cookies.getCookie(url);
            if (cookie != null && !cookie.isEmpty()) request.header("Cookie", cookie);
        }
        String method = options.getMethod().toUpperCase();
        RequestBody body = body(options, headers);
        boolean requires = method.equals("POST") || method.equals("PUT") || method.equals("PATCH") || method.equals("PROPPATCH") || method.equals("REPORT");
        if (body == null && requires) body = RequestBody.create(new byte[0], null);
        if (body != null && (method.equals("GET") || method.equals("HEAD"))) body = null;
        request.method(method, body);
        long timeout = Math.max(1, options.getTimeout());
        OkHttpClient client = OkHttp.client(options.isRedirect(), timeout);
        if (options.getCallTimeout() > 0) client = client.newBuilder().callTimeout(options.getCallTimeout(), TimeUnit.MILLISECONDS).build();
        return client.newCall(request.build());
    }

    private static RequestBody body(NetOptions options, Map<String, String> headers) {
        String type = headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase("Content-Type")).map(Map.Entry::getValue).findFirst().orElse(null);
        JsonElement data = options.getData();
        if (data != null && !data.isJsonNull()) {
            String postType = options.getPostType().toLowerCase();
            if (postType.equals("form") && data.isJsonObject()) {
                FormBody.Builder form = new FormBody.Builder();
                for (Map.Entry<String, String> entry : NetOptions.toMap(data).entrySet()) form.add(entry.getKey(), entry.getValue());
                return form.build();
            }
            if (postType.equals("form-data") && data.isJsonObject()) {
                MultipartBody.Builder multipart = new MultipartBody.Builder().setType(MultipartBody.FORM);
                for (Map.Entry<String, String> entry : NetOptions.toMap(data).entrySet()) multipart.addFormDataPart(entry.getKey(), entry.getValue());
                return multipart.build();
            }
            String text = data.isJsonPrimitive() ? data.getAsString() : data.toString();
            MediaType media = MediaType.parse(type != null ? type : postType.equals("raw") ? "text/plain; charset=utf-8" : "application/json; charset=utf-8");
            return RequestBody.create(text, media);
        }
        String raw = options.getBody();
        if (raw == null) return null;
        return RequestBody.create(raw, MediaType.parse(type != null ? type : "text/plain; charset=utf-8"));
    }

    private void storeCookies(NetOptions options, Response response) {
        if (!options.isCookie()) return;
        String url = response.request().url().toString();
        for (String value : response.headers("Set-Cookie")) {
            try {
                cookies.setCookie(url, value);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private static long ttl(String options) {
        if (options == null || options.isEmpty()) return 0;
        try {
            JsonElement element = JsonParser.parseString(options);
            if (element.isJsonObject() && element.getAsJsonObject().has("ttl")) return element.getAsJsonObject().get("ttl").getAsLong();
            if (element.isJsonPrimitive()) return element.getAsLong();
        } catch (RuntimeException ignored) {
        }
        return 0;
    }

    private static final class CacheEntry {
        final String value;
        final long expiresAt;

        CacheEntry(String value, long ttl) {
            this.value = value;
            this.expiresAt = ttl > 0 ? System.currentTimeMillis() + ttl : Long.MAX_VALUE;
        }

        boolean expired() {
            return System.currentTimeMillis() > expiresAt;
        }
    }

    /** 流式响应（{@link #requestStreamAsync}）。 */
    public final class StreamResult extends InputStream {
        public final int code;
        public final Map<String, Object> headers;
        public final String contentType;
        private final Response response;
        private final InputStream stream;

        StreamResult(Response response) {
            this.response = response;
            this.code = response.code();
            this.headers = Result.headers(response.headers());
            MediaType type = response.body().contentType();
            this.contentType = type == null ? null : type.toString();
            this.stream = response.body().byteStream();
        }

        @Override
        public int read() throws IOException {
            return stream.read();
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            return stream.read(bytes, offset, length);
        }

        @Override
        public void close() {
            children.remove(this);
            response.close();
        }
    }

    public static final class Result {

        public final Object code;
        public final Map<String, Object> headers;
        public final byte[] body;
        public final String error;
        private final boolean http;

        private Result(Object code, Map<String, Object> headers, byte[] body, String error, boolean http) {
            this.code = code;
            this.headers = headers;
            this.body = body;
            this.error = error;
            this.http = http;
        }

        public static Result failure(Throwable error) {
            String message = "Network request failed";
            if (error instanceof SSLException) message = "TLS verification failed";
            else if (error instanceof SocketTimeoutException || error instanceof InterruptedIOException && "timeout".equals(error.getMessage())) message = "Timed out";
            else if (error instanceof InterruptedIOException || error instanceof InterruptedException || error instanceof CancellationException) message = "Canceled";
            else if (error instanceof UnknownHostException) message = "Host resolution failed";
            else if (error instanceof IllegalArgumentException) message = "Invalid request options";
            return failure(error == null ? message : error.getClass().getSimpleName() + ": " + message);
        }

        static Result failure(String error) {
            return new Result("", new LinkedHashMap<>(), new byte[0], error, false);
        }

        static Result success(int code, Headers headers, byte[] body, boolean http) {
            return new Result(code, headers(headers), body, null, http);
        }

        static Map<String, Object> headers(Headers headers) {
            Map<String, Object> values = new LinkedHashMap<>();
            for (Map.Entry<String, List<String>> entry : headers.toMultimap().entrySet()) values.put(entry.getKey(), entry.getValue().size() == 1 ? entry.getValue().get(0) : entry.getValue());
            return values;
        }

        public String json(NetOptions options) {
            Map<String, Object> result = metadata();
            Object content = content(options);
            result.put("content", content instanceof byte[] ? toList((byte[]) content) : content);
            return GSON.toJson(result);
        }

        public Object[] parts(NetOptions options) {
            return new Object[]{GSON.toJson(metadata()), content(options)};
        }

        private Map<String, Object> metadata() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("code", code);
            result.put("headers", headers);
            if (error != null) result.put("error", error);
            return result;
        }

        private Object content(NetOptions options) {
            if (error != null) return "";
            switch (options.getBuffer()) {
                case 0:
                    return text(options);
                case 2:
                    return ByteString.of(body).base64();
                default:
                    return body;
            }
        }

        private static List<Integer> toList(byte[] bytes) {
            List<Integer> list = new ArrayList<>(bytes.length);
            for (byte b : bytes) list.add(b & 0xff);
            return list;
        }

        public String text() {
            return text(new NetOptions());
        }

        String text(NetOptions options) {
            if (!http) return new String(body, Charset.forName(options.getCharset()));
            try (ResponseBody response = ResponseBody.create(body, contentType())) {
                return response.string();
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }

        private MediaType contentType() {
            for (Map.Entry<String, Object> entry : headers.entrySet()) {
                if (!entry.getKey().equalsIgnoreCase("Content-Type")) continue;
                Object value = entry.getValue();
                if (value instanceof List) {
                    List<?> values = (List<?>) value;
                    value = values.get(values.size() - 1);
                }
                return MediaType.parse(String.valueOf(value));
            }
            return null;
        }
    }

    private static final class SessionCookies implements Cookies {
        private final List<Cookie> values = new ArrayList<>();

        @Override
        public synchronized String getCookie(String url) {
            HttpUrl target = HttpUrl.get(url);
            values.removeIf(cookie -> cookie.expiresAt() <= System.currentTimeMillis());
            return values.stream().filter(cookie -> cookie.matches(target))
                    .sorted(Comparator.comparingInt((Cookie cookie) -> cookie.path().length()).reversed())
                    .map(cookie -> cookie.name() + "=" + cookie.value()).collect(Collectors.joining("; "));
        }

        @Override
        public synchronized boolean setCookie(String url, String value) {
            Cookie cookie = Cookie.parse(HttpUrl.get(url), value);
            if (cookie == null) return false;
            values.removeIf(previous -> previous.name().equals(cookie.name()) && previous.domain().equals(cookie.domain()) && previous.path().equals(cookie.path()));
            if (cookie.expiresAt() > System.currentTimeMillis()) values.add(cookie);
            return true;
        }
    }
}
