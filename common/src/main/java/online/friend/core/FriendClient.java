package online.friend.core;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/** Account API plus the control WebSocket. All calls are asynchronous. */
public final class FriendClient {
    static final Gson GSON = new Gson();
    final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(10)).build();
    final URI base;
    volatile String token;
    private volatile WebSocket socket;
    private CompletableFuture<?> sendChain = CompletableFuture.completedFuture(null);
    private final Consumer<JsonObject> listener;

    public FriendClient(String url, Consumer<JsonObject> listener) {
        this.base = checkUrl(url);
        this.listener = listener;
    }

    /** HTTPS is required, except for a backend on this computer. */
    public static URI checkUrl(String url) {
        URI u = URI.create(url.trim().replaceAll("/+$", ""));
        String host = u.getHost();
        boolean local = "localhost".equals(host) || "127.0.0.1".equals(host);
        if (host == null || !("https".equals(u.getScheme()) || ("http".equals(u.getScheme()) && local)))
            throw new IllegalArgumentException("Backend URL must start with https://");
        return u;
    }

    URI ws(String path) { return URI.create(base.toString().replaceFirst("^http", "ws") + path); }

    public CompletableFuture<String> authenticate(boolean register, String user, String password) {
        JsonObject body = new JsonObject();
        body.addProperty("username", user);
        body.addProperty("password", password);
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/api/" + (register ? "register" : "login")))
                .timeout(Duration.ofSeconds(15)).header("content-type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body))).build();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofString()).thenApply(res -> {
            JsonObject o = GSON.fromJson(res.body(), JsonObject.class);
            if (res.statusCode() != 200)
                throw new IllegalStateException(o != null && o.has("error") ? o.get("error").getAsString() : "HTTP " + res.statusCode());
            return o.get("token").getAsString();
        });
    }

    public CompletableFuture<Void> connect(String authToken) {
        this.token = authToken;
        return http.newWebSocketBuilder().header("Authorization", "Bearer " + authToken)
                .connectTimeout(Duration.ofSeconds(10)).buildAsync(ws("/ws"), new WebSocket.Listener() {
                    private final StringBuilder text = new StringBuilder();

                    @Override public CompletionStage<?> onText(WebSocket w, CharSequence data, boolean last) {
                        text.append(data);
                        if (last) {
                            try { listener.accept(GSON.fromJson(text.toString(), JsonObject.class)); }
                            catch (RuntimeException e) { System.err.println("[FRIEND online] " + e); }
                            text.setLength(0);
                        }
                        w.request(1);
                        return null;
                    }

                    @Override public CompletionStage<?> onClose(WebSocket w, int code, String reason) {
                        closed(w);
                        return null;
                    }

                    @Override public void onError(WebSocket w, Throwable error) { closed(w); }
                }).thenAccept(w -> socket = w);
    }

    private void closed(WebSocket w) {
        if (socket != w) return;
        socket = null;
        JsonObject o = new JsonObject();
        o.addProperty("type", "disconnected");
        listener.accept(o);
    }

    public boolean connected() { return socket != null; }

    /** send("invite.send", "name", "Alex", "kind", "world") */
    public synchronized void send(String type, String... pairs) {
        WebSocket w = socket;
        if (w == null) return;
        JsonObject o = new JsonObject();
        o.addProperty("type", type);
        for (int i = 0; i + 1 < pairs.length; i += 2) o.addProperty(pairs[i], pairs[i + 1]);
        String json = GSON.toJson(o);
        sendChain = sendChain.handle((a, b) -> null).thenCompose(x -> w.sendText(json, true));
    }

    public void disconnect() {
        WebSocket w = socket;
        socket = null;
        if (w != null) w.abort();
    }

    public void logout() throws IOException, InterruptedException {
        http.send(HttpRequest.newBuilder(URI.create(base + "/api/logout")).timeout(Duration.ofSeconds(5))
                .header("Authorization", "Bearer " + token).POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.discarding());
        disconnect();
    }
}
