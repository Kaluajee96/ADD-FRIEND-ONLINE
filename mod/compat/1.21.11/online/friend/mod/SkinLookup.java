package online.friend.mod;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.text.Text;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

final class SkinLookup {
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(6)).build();
    private static final Map<String, SkinTextures> CACHE = new ConcurrentHashMap<>();
    private static final Set<String> PENDING = ConcurrentHashMap.newKeySet();
    private static final Set<String> MISSING = ConcurrentHashMap.newKeySet();

    private SkinLookup() { }

    static void request(String username) {
        if (username == null || !username.matches("[A-Za-z0-9_]{3,16}")) return;
        String key = username.toLowerCase(java.util.Locale.ROOT);
        if (CACHE.containsKey(key) || MISSING.contains(key) || !PENDING.add(key)) return;

        CompletableFuture.runAsync(() -> {
            try {
                HttpRequest request = HttpRequest.newBuilder(
                        URI.create("https://api.mojang.com/users/profiles/minecraft/" + username))
                        .timeout(Duration.ofSeconds(8)).GET().build();
                HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200) {
                    MISSING.add(key);
                    PENDING.remove(key);
                    return;
                }

                JsonObject profile = JsonParser.parseString(response.body()).getAsJsonObject();
                String compactUuid = profile.get("id").getAsString();
                String dashedUuid = compactUuid.replaceFirst(
                        "^(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})$",
                        "$1-$2-$3-$4-$5");
                UUID uuid = UUID.fromString(dashedUuid);

                MinecraftClient client = MinecraftClient.getInstance();
                client.execute(() -> client.getSkinProvider()
                        .fetchSkinTextures(new GameProfile(uuid, username))
                        .whenComplete((result, error) -> client.execute(() -> {
                            PENDING.remove(key);
                            if (error == null && result != null && result.isPresent()) CACHE.put(key, result.get());
                            else MISSING.add(key);
                        })));
            } catch (Exception error) {
                PENDING.remove(key);
                MISSING.add(key);
                System.err.println("[FRIEND online] Could not load skin for " + username + ": " + error.getMessage());
            }
        });
    }

    static void draw(DrawContext context, String username, int x, int y, int size) {
        String key = username.toLowerCase(java.util.Locale.ROOT);
        SkinTextures skin = CACHE.get(key);
        if (skin != null) {
            PlayerSkinDrawer.draw(context, skin, x, y, size);
            return;
        }
        request(username);
        context.fill(x, y, x + size, y + size, 0xFF263650);
        String letter = username.isEmpty() ? "?" : username.substring(0, 1).toUpperCase(java.util.Locale.ROOT);
        context.drawCenteredTextWithShadow(MinecraftClient.getInstance().textRenderer,
                Text.literal(letter), x + size / 2, y + (size - 9) / 2, 0xFFFFFFFF);
    }
}
