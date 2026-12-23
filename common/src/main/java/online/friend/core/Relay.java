package online.friend.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.WritableByteChannel;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** Carries Minecraft's TCP stream over the backend, so no player learns another's IP. */
public final class Relay implements AutoCloseable {
    private final FriendClient client;
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private volatile ServerSocket listener;
    private volatile boolean closed;

    public Relay(FriendClient client) { this.client = client; }

    /** Guest side: returns a loopback port for Minecraft to connect to. */
    public int listen(String session) throws IOException {
        ServerSocket server = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
        listener = server;
        thread(() -> {
            try {
                while (!closed) {
                    Socket s = server.accept();
                    sockets.add(s);
                    thread(() -> pipe(s, "/relay?session=" + session));
                }
            } catch (IOException ignored) { }
        });
        return server.getLocalPort();
    }

    /** Host side: connect one relayed guest to the world opened on localPort. */
    public void serve(String stream, int localPort) {
        thread(() -> {
            try {
                Socket s = new Socket("127.0.0.1", localPort);
                sockets.add(s);
                pipe(s, "/relay?stream=" + stream);
            } catch (IOException e) {
                System.err.println("[FRIEND online] world not reachable: " + e);
            }
        });
    }

    private void pipe(Socket socket, String path) {
        WebSocket ws = null;
        try {
            socket.setTcpNoDelay(true);
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();
            WritableByteChannel channel = Channels.newChannel(out);
            ws = client.http.newWebSocketBuilder().header("Authorization", "Bearer " + client.token)
                    .buildAsync(client.ws(path), new WebSocket.Listener() {
                        @Override public CompletionStage<?> onBinary(WebSocket w, ByteBuffer data, boolean last) {
                            try {
                                while (data.hasRemaining()) channel.write(data);
                                w.request(1);
                            } catch (IOException e) { drop(socket); w.abort(); }
                            return null;
                        }

                        @Override public CompletionStage<?> onClose(WebSocket w, int code, String reason) {
                            drop(socket);
                            return null;
                        }

                        @Override public void onError(WebSocket w, Throwable error) { drop(socket); }
                    }).get(10, TimeUnit.SECONDS);
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) ws.sendBinary(ByteBuffer.wrap(buf, 0, n), true).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            if (!closed && !socket.isClosed()) System.err.println("[FRIEND online] relay: " + e);
        } finally {
            drop(socket);
            if (ws != null) ws.abort();
        }
    }

    private void drop(Socket s) {
        sockets.remove(s);
        try { s.close(); } catch (IOException ignored) { }
    }

    private static void thread(Runnable r) {
        Thread t = new Thread(r, "friend-online-relay");
        t.setDaemon(true);
        t.start();
    }

    @Override public void close() {
        closed = true;
        try { if (listener != null) listener.close(); } catch (IOException ignored) { }
        sockets.forEach(this::drop);
    }
}
