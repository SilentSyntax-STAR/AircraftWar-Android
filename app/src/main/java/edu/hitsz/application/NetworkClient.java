package edu.hitsz.application;

import android.os.Handler;
import android.os.Looper;
import okhttp3.*;
import org.json.*;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

public final class NetworkClient {
    private static final long MAX_RESPONSE_BYTES = 256 * 1024;

    public interface Reply { void accept(JSONObject result, String error); }
    public interface Events { void event(JSONObject message); void disconnected(String reason); }
    private final Handler main = new Handler(Looper.getMainLooper());
    private final OkHttpClient client = new OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).pingInterval(10, TimeUnit.SECONDS).build();
    private WebSocket socket;
    private volatile int generation;
    private volatile boolean released;
    public static String normalize(String input) {
        String value = input.trim().replaceAll("/+$", "");
        HttpUrl url = HttpUrl.parse(value);
        if (url == null || !(url.scheme().equals("http") || url.scheme().equals("https")) ||
                !url.encodedPath().equals("/") || url.query() != null || url.fragment() != null || !url.username().isEmpty() || !url.password().isEmpty())
            throw new IllegalArgumentException("请输入服务器地址，例如 http://192.168.1.10:8080");
        return url.toString().replaceAll("/+$", "");
    }
    public void request(String base, String path, JSONObject body, Reply reply) {
        request(base, path, body, "", reply);
    }
    public void request(String base, String path, JSONObject body, String token, Reply reply) {
        if (released) return;
        final Request request;
        try {
            Request.Builder builder = new Request.Builder().url(base + path);
            if (!token.isEmpty()) builder.header("Authorization", "Bearer " + token);
            if (body != null) builder.post(RequestBody.create(body.toString(), MediaType.get("application/json; charset=utf-8")));
            request = builder.build();
        } catch (IllegalArgumentException e) {
            deliver(reply, null, "服务器地址或请求参数无效，请检查设置");
            return;
        }
        client.newCall(request).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) { deliver(reply, null, "连接失败，请检查服务器地址及网络"); }
            @Override public void onResponse(Call call, Response response) {
                try (response) {
                    ResponseBody responseBody = response.body();
                    if (responseBody != null && (responseBody.contentLength() > MAX_RESPONSE_BYTES
                            || responseBody.source().request(MAX_RESPONSE_BYTES + 1))) {
                        deliver(reply, null, "服务器响应过大");
                        return;
                    }
                    JSONObject data = new JSONObject(responseBody == null ? "{}" : responseBody.string());
                    String error = response.isSuccessful() ? null : data.optString("error", "服务器请求失败");
                    deliver(reply, data, error);
                } catch (Exception e) { deliver(reply, null, "服务器响应格式异常"); }
            }
        });
    }
    private void deliver(Reply reply, JSONObject data, String error) {
        if (released) return;
        main.post(() -> { if (!released) reply.accept(data, error); });
    }
    public void connect(String base, JSONObject firstMessage, Events events) {
        if (released) return;
        close();
        int token = generation;
        final Request request;
        try {
            request = new Request.Builder().url(base + "/ws").build();
        } catch (IllegalArgumentException invalid) {
            disconnected(token, events, "服务器地址无效，请检查设置");
            return;
        }
        socket = client.newWebSocket(request, new WebSocketListener() {
            @Override public void onOpen(WebSocket ws, Response response) { if (token == generation) ws.send(firstMessage.toString()); else ws.cancel(); }
            @Override public void onMessage(WebSocket ws, String text) {
                try { JSONObject data = new JSONObject(text); main.post(() -> { if (token == generation) events.event(data); }); }
                catch (JSONException e) { ws.close(1003, "Invalid JSON"); }
            }
            @Override public void onClosing(WebSocket ws, int code, String reason) { ws.close(code, reason); }
            @Override public void onClosed(WebSocket ws, int code, String reason) {
                disconnected(token, events, "连接已关闭");
            }
            @Override public void onFailure(WebSocket ws, Throwable t, Response response) {
                disconnected(token, events, "连接中断，请检查服务器是否启动");
            }
        });
    }
    private void disconnected(int token, Events events, String reason) {
        main.post(() -> {
            if (token != generation) return;
            generation++;
            socket = null;
            events.disconnected(reason);
        });
    }
    public void send(JSONObject data) { if (socket != null) socket.send(data.toString()); }
    public void close() { generation++; if (socket != null) { socket.close(1000, "leave"); socket = null; } }
    public void release() {
        if (released) return;
        released = true;
        close();
        main.removeCallbacksAndMessages(null);
        client.dispatcher().cancelAll();
        client.connectionPool().evictAll();
        client.dispatcher().executorService().shutdown();
    }
    public static JSONObject json(Object... pairs) {
        JSONObject result = new JSONObject();
        try { for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]); }
        catch (JSONException e) { throw new IllegalArgumentException(e); }
        return result;
    }
}
