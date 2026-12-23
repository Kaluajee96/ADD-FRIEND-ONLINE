import com.google.gson.JsonObject;
import java.io.DataInputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import online.friend.core.FriendClient;
import online.friend.core.Relay;

/** Two real clients against a running backend; an echo server stands in for the Minecraft world. */
public class RelayE2E {
    static final LinkedBlockingQueue<JsonObject> A = new LinkedBlockingQueue<>(), B = new LinkedBlockingQueue<>();

    static JsonObject await(LinkedBlockingQueue<JsonObject> q, String type, String contains) throws Exception {
        for (JsonObject o; (o = q.poll(10, TimeUnit.SECONDS)) != null; )
            if (o.get("type").getAsString().equals(type) && o.toString().contains(contains)) return o;
        throw new AssertionError("timed out waiting for " + type + " " + contains);
    }

    public static void main(String[] args) throws Exception {
        FriendClient host = new FriendClient(args[0], A::add), guest = new FriendClient(args[0], B::add);
        host.connect(host.authenticate(true, "HostPlayer", "password-one").get()).get();
        guest.connect(guest.authenticate(true, "GuestPlayer", "password-two").get()).get();
        host.send("friend.request", "name", "GuestPlayer");
        await(B, "state", "HostPlayer");
        guest.send("friend.accept", "name", "HostPlayer");
        await(A, "state", "\"friends\":[{\"name\":\"GuestPlayer\",\"status\":\"online\"}]");

        ServerSocket echo = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
        new Thread(() -> {
            try (Socket s = echo.accept()) { s.getInputStream().transferTo(s.getOutputStream()); }
            catch (Exception ignored) { }
        }).start();

        host.send("host.start");
        host.send("invite.send", "name", "GuestPlayer", "kind", "world");
        String invite = await(B, "state", "\"kind\":\"world\"").getAsJsonArray("invites").get(0).getAsJsonObject().get("id").getAsString();
        guest.send("invite.accept", "id", invite);
        String session = await(B, "join", "session").get("session").getAsString();

        Relay hostRelay = new Relay(host), guestRelay = new Relay(guest);
        Socket mc = new Socket("127.0.0.1", guestRelay.listen(session));
        mc.setSoTimeout(20000);
        byte[] sent = new byte[5 * 1024 * 1024];
        new Random(1).nextBytes(sent);
        new Thread(() -> { try { mc.getOutputStream().write(sent); } catch (Exception e) { e.printStackTrace(); } }).start();
        hostRelay.serve(await(A, "relay.open", session).get("stream").getAsString(), echo.getLocalPort());
        byte[] back = new byte[sent.length];
        new DataInputStream(mc.getInputStream()).readFully(back);
        if (!Arrays.equals(sent, back)) throw new AssertionError("bytes differ");
        System.out.println("PASS: 5 MiB relayed both ways intact");

        guest.send("block", "name", "HostPlayer");
        if (mc.getInputStream().read() != -1) throw new AssertionError("block did not cut the connection");
        System.out.println("PASS: blocking cut the live connection");
        guestRelay.close(); hostRelay.close(); host.disconnect(); guest.disconnect(); echo.close();
        System.exit(0);
    }
}
