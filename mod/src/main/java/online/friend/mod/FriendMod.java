package online.friend.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.toast.SystemToast;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.text.Text;
import online.friend.core.FriendClient;
import online.friend.core.Relay;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

public final class FriendMod implements ClientModInitializer {
    static final Properties config = new Properties();
    static JsonObject state = new JsonObject();
    static JsonArray players = new JsonArray();
    static List<JsonObject> searchResults = new ArrayList<>();
    static String searchQuery = "";
    static FriendClient client;
    private static final Map<String, String> statuses = new HashMap<>();
    private static Relay hostRelay, guestRelay;
    private static int hostPort, ticks;
    private static boolean connecting;

    private static Path configFile() { return FabricLoader.getInstance().getConfigDir().resolve("friend-online.properties"); }

    @Override public void onInitializeClient() {
        if (Files.exists(configFile())) {
            try (Reader r = Files.newBufferedReader(configFile())) { config.load(r); }
            catch (IOException e) { System.err.println("[FRIEND online] " + e); }
        }
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (screen instanceof TitleScreen || screen instanceof GameMenuScreen) {
                Screens.getButtons(screen).add(ButtonWidget.builder(Text.literal("FRIEND online"),
                        b -> mc.setScreen(connected() ? new FriendsScreen(screen) : new LoginScreen(screen)))
                        .dimensions(width - 106, 6, 100, 20).build());
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(FriendMod::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> mc.execute(() -> {
            if (guestRelay != null) { guestRelay.close(); guestRelay = null; }
        }));
        if (config.getProperty("token") != null) connect(config.getProperty("token"));
    }

    static void save() {
        try (Writer w = Files.newBufferedWriter(configFile())) { config.store(w, "FRIEND online - keep the token private"); }
        catch (IOException e) { System.err.println("[FRIEND online] " + e); }
    }

    static boolean connected() { return client != null && client.connected(); }

    static void login(boolean register, String url, String user, String password) {
        try {
            FriendClient c = newClient(url);
            c.authenticate(register, user, password).whenComplete((token, error) -> MinecraftClient.getInstance().execute(() -> {
                if (error != null) { toast("Login failed", cause(error)); return; }
                config.setProperty("backendUrl", url);
                config.setProperty("token", token);
                save();
                connect(token);
            }));
        } catch (RuntimeException e) { toast("FRIEND online", e.getMessage()); }
    }

    private static FriendClient newClient(String url) {
        return new FriendClient(url, m -> MinecraftClient.getInstance().execute(() -> receive(m)));
    }

    private static void connect(String token) {
        if (connecting || connected()) return;
        try {
            client = newClient(config.getProperty("backendUrl", ""));
            connecting = true;
            client.connect(token).whenComplete((v, error) -> MinecraftClient.getInstance().execute(() -> {
                connecting = false;
                if (error == null && MinecraftClient.getInstance().currentScreen instanceof LoginScreen s) s.done();
            }));
        } catch (RuntimeException e) { toast("FRIEND online", e.getMessage()); }
    }

    private static String cause(Throwable t) {
        while (t.getCause() != null) t = t.getCause();
        return t.getMessage() == null ? "Cannot reach the server" : t.getMessage();
    }

    static void logout() {
        FriendClient c = client;
        client = null;
        config.remove("token");
        save();
        reset();
        Thread t = new Thread(() -> {
            try { c.logout(); } catch (Exception e) { c.disconnect(); }
        });
        t.setDaemon(true);
        t.start();
    }

    private static void reset() {
        state = new JsonObject();
        players = new JsonArray();
        statuses.clear();
        searchResults.clear();
        searchQuery = "";
        if (hostRelay != null) { hostRelay.close(); hostRelay = null; }
        if (guestRelay != null) { guestRelay.close(); guestRelay = null; }
    }

    private static void receive(JsonObject m) {
        MinecraftClient mc = MinecraftClient.getInstance();
        switch (m.get("type").getAsString()) {
            case "state" -> {
                state = m;
                for (JsonElement e : array("friends")) {
                    JsonObject f = e.getAsJsonObject();
                    statuses.put(f.get("name").getAsString(), f.get("status").getAsString());
                }
                refresh();
            }
            case "presence" -> {
                String name = m.get("name").getAsString(), now = m.get("status").getAsString();
                String before = statuses.put(name, now);
                boolean changed = now.equals("offline") || before == null || before.equals("offline");
                if (changed && !now.equals(before) && Boolean.parseBoolean(config.getProperty("notifications", "true")))
                    toast(name, now.equals("offline") ? "went offline" : "is online");
            }
            case "info", "error" -> toast("FRIEND online", m.get("message").getAsString());
            case "players" -> {
                players = m.has("players") ? m.getAsJsonArray("players") : new JsonArray();
                refresh();
            }
            case "search" -> {
                searchResults = new ArrayList<>();
                if (m.has("players")) m.getAsJsonArray("players").forEach(e -> searchResults.add(e.getAsJsonObject()));
                refresh();
            }
            case "player.status" -> {
                String name = m.get("name").getAsString();
                updatePlayerStatus(players, m);
                boolean foundInSearch = false;
                for (JsonObject player : searchResults) {
                    if (player.get("name").getAsString().equalsIgnoreCase(name)) {
                        copyPlayerUpdate(player, m);
                        foundInSearch = true;
                        break;
                    }
                }
                if (!foundInSearch && !searchQuery.isEmpty()
                        && name.toLowerCase(java.util.Locale.ROOT).startsWith(searchQuery.toLowerCase(java.util.Locale.ROOT))) {
                    searchResults.add(m.deepCopy());
                }
                refresh();
            }
            case "join" -> join(m);
            case "relay.open" -> {
                if (hostRelay != null) hostRelay.serve(m.get("stream").getAsString(), hostPort);
            }
            case "disconnected" -> { reset(); refresh(); }
            default -> { }
        }
    }

    static JsonArray array(String key) { return state.has(key) ? state.getAsJsonArray(key) : new JsonArray(); }

    private static void updatePlayerStatus(JsonArray list, JsonObject update) {
        String name = update.get("name").getAsString();
        for (JsonElement element : list) {
            JsonObject player = element.getAsJsonObject();
            if (player.get("name").getAsString().equalsIgnoreCase(name)) {
                copyPlayerUpdate(player, update);
                return;
            }
        }
        list.add(update.deepCopy());
    }

    private static void copyPlayerUpdate(JsonObject target, JsonObject update) {
        for (String key : new String[]{"status", "friend", "incomingRequest", "outgoingRequest"}) {
            if (update.has(key)) target.add(key, update.get(key).deepCopy());
        }
    }

    private static void refresh() {
        if (MinecraftClient.getInstance().currentScreen instanceof FriendsScreen s) s.rebuild();
    }

    static void inviteWorld(String name) {
        MinecraftClient mc = MinecraftClient.getInstance();
        IntegratedServer server = mc.getServer();
        if (server == null) { toast("FRIEND online", "Open a singleplayer world first"); return; }
        if (server.isRemote()) {
            hostPort = server.getServerPort();
        } else {
            try (ServerSocket free = new ServerSocket(0)) { hostPort = free.getLocalPort(); }
            catch (IOException e) { toast("FRIEND online", "No free port"); return; }
            if (!server.openToLan(null, false, hostPort)) { toast("FRIEND online", "Could not open the world"); return; }
        }
        if (hostRelay == null) hostRelay = new Relay(client);
        client.send("host.start");
        client.send("invite.send", "name", name, "kind", "world");
    }

    static void inviteServer(String name) {
        ServerInfo server = MinecraftClient.getInstance().getCurrentServerEntry();
        if (server == null || server.address.startsWith("127.") || server.address.startsWith("localhost"))
            toast("FRIEND online", "Join a multiplayer server first");
        else client.send("invite.send", "name", name, "kind", "server", "address", server.address);
    }

    static void accept(String inviteId) {
        if (MinecraftClient.getInstance().world != null) toast("FRIEND online", "Save and quit to title, then accept");
        else client.send("invite.accept", "id", inviteId);
    }

    private static void join(JsonObject m) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world != null) return;
        String address;
        if (m.get("kind").getAsString().equals("world")) {
            if (guestRelay != null) guestRelay.close();
            guestRelay = new Relay(client);
            try { address = "127.0.0.1:" + guestRelay.listen(m.get("session").getAsString()); }
            catch (IOException e) { toast("FRIEND online", "Cannot start the relay"); return; }
        } else address = m.get("address").getAsString();
        ConnectScreen.connect(new TitleScreen(), mc, ServerAddress.parse(address),
                new ServerInfo("FRIEND online", address, ServerInfo.ServerType.OTHER), false, null);
    }

    private static void tick(MinecraftClient mc) {
        if (++ticks % 100 != 0) return;
        if (hostRelay != null && mc.getServer() == null) {
            hostRelay.close();
            hostRelay = null;
            if (connected()) client.send("host.stop");
        }
        if (connected()) client.send("status", "status", mc.world == null ? "online" : "in-game");
        else if (ticks % 600 == 0 && config.getProperty("token") != null) connect(config.getProperty("token"));
    }

    static void toast(String title, String body) {
        SystemToast.add(MinecraftClient.getInstance().getToastManager(), SystemToast.Type.PERIODIC_NOTIFICATION,
                Text.literal(title), Text.literal(body));
    }
}
