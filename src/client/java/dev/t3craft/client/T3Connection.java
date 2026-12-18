package dev.t3craft.client;

import com.google.gson.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;

// T3 Code Nightly, orchestration protocol 2. Only the local client owns this connection.
class T3Connection implements WebSocket.Listener, AutoCloseable {
    private static final String LOCAL = "127.0.0.1:3773";
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4))
            .version(HttpClient.Version.HTTP_1_1).proxy(HttpClient.Builder.NO_PROXY).build();
    private static final Pattern SESSION = Pattern.compile("t3_session_[0-9]+(?:_[a-f0-9]+)?=[A-Za-z0-9._~%+/=-]{12,4096}");
    private final StringBuilder buffer = new StringBuilder();
    private final Consumer<JsonObject> receive;
    private final Consumer<String> failure;
    private volatile WebSocket socket;
    private volatile boolean closed;
    private String cookie;
    volatile String environmentId="";
    private CompletableFuture<?> outgoing = CompletableFuture.completedFuture(null);
    private final String address;
    private final Path session;
    private final String serverId;
    private RelaySession relay;

    T3Connection(String serverId,Consumer<JsonObject> receive,Consumer<String> failure) {
        if(!ConnectCatalog.uuid(serverId)) throw new IllegalArgumentException();
        this.serverId=serverId;
        this.session=null;
        this.receive=receive;
        this.failure=failure;
        this.address=null;
    }

    T3Connection(Path session, Consumer<JsonObject> receive, Consumer<String> failure) {
        this(3773, session, receive, failure);
    }

    // Package-private loopback override for the isolated integration test.
    T3Connection(int port, Path session, Consumer<JsonObject> receive, Consumer<String> failure) {
        this.serverId="";
        this.session = session;
        this.receive = receive;
        this.failure = failure;
        address = port == 3773 ? LOCAL : "127.0.0.1:" + port;
    }

    void connect() {
        Thread.startVirtualThread(() -> {
            try {
                if(!serverId.isEmpty()) {
                    relay=RelaySession.open(serverId);
                    if(closed) return;
                    environmentId=serverId;
                    socket=HTTP.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(15)).buildAsync(relay.socket(),this).join();
                    if(closed) socket.abort();
                    else request("1","subscribeShell",new JsonObject());
                    return;
                }
                if (!Files.isRegularFile(session, LinkOption.NOFOLLOW_LINKS) || Files.size(session) > 4200) {
                    fail("Run pair.command to connect to T3 Code.");
                    return;
                }
                cookie = Files.readString(session).strip();
                if (!SESSION.matcher(cookie).matches()) {
                    fail("Invalid session. Run pair.command.");
                    return;
                }
                var request = HttpRequest.newBuilder(URI.create("http://" + address + "/.well-known/t3/environment"))
                        .timeout(Duration.ofSeconds(5)).GET().build();
                var response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200 || JsonParser.parseString(response.body()).getAsJsonObject()
                        .get("orchestrationProtocolVersion").getAsInt() != 2) {
                    fail("Unsupported T3 Code version.");
                    return;
                }
                environmentId=str(JsonParser.parseString(response.body()).getAsJsonObject(),"environmentId");
                if (closed) return;
                socket = HTTP.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(6)).header("Cookie", cookie)
                        .buildAsync(URI.create("ws://" + address + "/ws?orchestrationProtocol=2"), this).join();
                if (closed) socket.abort();
                else request("1", "subscribeShell", new JsonObject());
            } catch (Exception e) {
                if(!serverId.isEmpty()) {
                    fail(e instanceof ConnectAccount.Problem p?p.getMessage():"Remote server unavailable. Check T3 Connect.");
                    return;
                }
                fail(e.getCause() instanceof WebSocketHandshakeException
                        ? "Session expired. Run pair.command." : "Open T3 Code on this Mac.");
            }
        });
    }

    void request(String id, String method, JsonObject payload) {
        rpc(id,"orchestration."+method,payload);
    }
    void rpc(String id, String method, JsonObject payload) {
        send(obj("_tag","Request","id",id,"tag",method,"payload",payload,"headers",new JsonArray()));
    }
    // A signed path stays on the server that supplied it. No redirects, proxies or shared cookies.
    byte[] transfer(String path, byte[] upload, String mime, int limit) throws Exception {
        if (closed || !path.startsWith("/api/")) throw new java.io.IOException();
        HttpRequest.Builder request;
        if(!serverId.isEmpty()) {
            if(relay==null) throw new java.io.IOException();
            request=relay.authorized(upload==null?"GET":"POST",path);
        } else {
            if(cookie==null) throw new java.io.IOException();
            request=HttpRequest.newBuilder(URI.create("http://"+address+path)).header("Cookie",cookie);
        }
        request.timeout(Duration.ofSeconds(18)).header("x-t3-orchestration-protocol","2");
        if (upload!=null) request.header("Content-Type",mime).POST(HttpRequest.BodyPublishers.ofByteArray(upload));
        var exchange=HTTP.sendAsync(request.build(),HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(),limit));
        try {
            var result=exchange.get(18,TimeUnit.SECONDS);
            if (result.statusCode()/100!=2) throw new java.io.IOException();
            return result.body();
        } finally { if (!exchange.isDone()) exchange.cancel(true); }
    }

    void interrupt(String id) { send(obj("_tag","Interrupt","requestId",id,"interruptors",new JsonArray())); }
    void ping() { send(obj("_tag","Ping")); }

    // java.net.http permits only one outstanding text write. Never wait on the game thread.
    private synchronized void send(JsonObject message) {
        if (closed || socket == null) return;
        String frame = message.toString();
        outgoing = outgoing.thenComposeAsync(ignored -> socket.sendText(frame, true))
                .whenComplete((ignored, error) -> { if (error != null) fail("Connection lost."); });
    }

    @Override public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
        if (buffer.length() + data.length() > 32*1024*1024) {
            fail("This thread is too large to load.");
            return null;
        }
        buffer.append(data);
        if (last) {
            try {
                var msg = JsonParser.parseString(buffer.toString()).getAsJsonObject();
                if ("Chunk".equals(str(msg,"_tag"))) send(obj("_tag","Ack","requestId",str(msg,"requestId")));
                if (!closed) receive.accept(msg);
            } catch (RuntimeException e) { fail("Unexpected response from T3 Code."); }
            buffer.setLength(0);
        }
        ws.request(1);
        return null;
    }
    @Override public void onError(WebSocket ws, Throwable error) { fail("Disconnected from T3 Code."); }
    @Override public CompletionStage<?> onClose(WebSocket ws, int status, String reason) {
        fail("Disconnected from T3 Code.");
        return null;
    }
    private synchronized void fail(String reason) {
        if (closed) return;
        close();
        failure.accept(reason);
    }
    @Override public synchronized void close() {
        closed = true;
        if (socket != null) socket.abort();
    }

    static JsonObject obj(Object... pairs) {
        var out = new JsonObject();
        for (int i=0; i<pairs.length; i+=2) {
            String key = (String)pairs[i];
            switch (pairs[i+1]) {
                case JsonElement e -> out.add(key,e);
                case Number n -> out.addProperty(key,n);
                case Boolean b -> out.addProperty(key,b);
                case String s -> out.addProperty(key,s);
                default -> throw new IllegalArgumentException(key);
            }
        }
        return out;
    }
    static String str(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }
    static JsonObject child(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonObject() ? o.getAsJsonObject(key) : new JsonObject();
    }
    static JsonArray rows(JsonObject o, String key) {
        return o!=null && o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
    }
}
