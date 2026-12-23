package online.friend.mod;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

final class FriendsScreen extends Screen {
    private record Action(String label, Runnable run) { }
    private record Row(String name, String status, int color, List<Action> actions) { }

    private static final String[] TABS = {"Players", "Friends", "Requests", "Invites", "Blocked", "Settings"};
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREEN = 0xFF55FF55;
    private static final int GRAY = 0xFFAAAAAA;
    private static final int YELLOW = 0xFFFFFF55;

    private final Screen parent;
    private final List<Row> shown = new ArrayList<>();
    private TextFieldWidget input;
    private int tab;
    private int page;

    FriendsScreen(Screen parent) {
        super(Text.literal("ADD FRIEND - Minecraft Mod"));
        this.parent = parent;
    }

    void rebuild() {
        boolean typing = input != null && input.isFocused();
        String previous = input == null ? FriendMod.searchQuery : input.getText();
        clearAndInit();
        if (tab == 0 && input != null) {
            input.setText(previous);
            if (typing) setFocused(input);
        }
    }

    private ButtonWidget button(String label, int x, int y, int w, Runnable run) {
        return addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> run.run())
                .dimensions(x, y, w, 20).build());
    }

    private int panelWidth() { return Math.max(280, Math.min(520, width - 16)); }
    private int left() { return (width - panelWidth()) / 2; }

    @Override protected void init() {
        int w = panelWidth();
        int x = left();
        int tabWidth = w / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            int target = i;
            button(TABS[i], x + i * tabWidth, 25, tabWidth - 2, () -> {
                tab = target;
                page = 0;
                clearAndInit();
            }).active = tab != i;
        }

        int top = 54;
        if (tab == 0) {
            String old = input == null ? "" : input.getText();
            int searchWidth = w - 132;
            input = addDrawableChild(new TextFieldWidget(textRenderer, x, top, searchWidth, 20,
                    Text.literal("Search Minecraft username")));
            input.setMaxLength(16);
            input.setPlaceholder(Text.literal("Enter username..."));
            input.setText(old);
            button("Search", x + searchWidth + 4, top, 62, () -> {
                FriendMod.searchQuery = input.getText().trim();
                page = 0;
                if (FriendMod.searchQuery.length() >= 2) {
                    FriendMod.client.send("search", "query", FriendMod.searchQuery);
                } else if (FriendMod.searchQuery.isEmpty()) {
                    FriendMod.searchResults.clear();
                    FriendMod.client.send("players.list");
                    clearAndInit();
                } else {
                    FriendMod.searchResults.clear();
                    page = 0;
                    clearAndInit();
                    FriendMod.toast("Player search", "Enter at least 2 characters");
                }
            });
            button("All", x + searchWidth + 70, top, 58, () -> {
                FriendMod.searchQuery = "";
                FriendMod.searchResults.clear();
                FriendMod.client.send("players.list");
                page = 0;
                clearAndInit();
            });
            top += 28;
        }

        List<Row> rows = rows();
        int rowHeight = 34;
        int perPage = Math.max(1, (height - top - 36) / rowHeight);
        int maxPage = Math.max(0, (rows.size() - 1) / perPage);
        page = Math.min(page, maxPage);
        shown.clear();

        int from = page * perPage;
        int to = Math.min(rows.size(), from + perPage);
        for (int i = from; i < to; i++) {
            Row row = rows.get(i);
            int y = top + shown.size() * rowHeight;
            int bx = x + w;
            for (int a = row.actions().size() - 1; a >= 0; a--) {
                Action action = row.actions().get(a);
                int buttonWidth = action.label().length() > 6 ? 66 : 56;
                bx -= buttonWidth + 3;
                button(action.label(), bx, y + 3, buttonWidth, action.run());
            }
            shown.add(row);
        }

        button("<", x, height - 27, 28, () -> {
            page = Math.max(0, page - 1);
            clearAndInit();
        });
        button(">", x + 32, height - 27, 28, () -> {
            page = Math.min(maxPage, page + 1);
            clearAndInit();
        });
        button("Done", x + w - 76, height - 27, 76, this::close);
    }

    private static Action send(String label, String type, String key, String value) {
        return new Action(label, () -> {
            if (FriendMod.client != null) FriendMod.client.send(type, key, value);
        });
    }

    private static int statusColor(String status) {
        return switch (status) {
            case "in-game" -> YELLOW;
            case "online" -> GREEN;
            default -> GRAY;
        };
    }

    private List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        switch (tab) {
            case 0 -> {
                List<JsonObject> source = FriendMod.searchQuery.isEmpty()
                        ? objects(FriendMod.players) : FriendMod.searchResults;
                for (JsonObject p : source) {
                    String name = string(p, "name", "Unknown");
                    String status = string(p, "status", "offline");
                    boolean isFriend = bool(p, "friend");
                    boolean incoming = bool(p, "incomingRequest");
                    boolean outgoing = bool(p, "outgoingRequest");
                    List<Action> actions = new ArrayList<>();
                    if (incoming) actions.add(send("Accept", "friend.accept", "name", name));
                    else if (isFriend) actions.add(new Action("Friend", () -> FriendMod.toast(name, "Already in your friend list")));
                    else if (outgoing) actions.add(new Action("Pending", () -> FriendMod.toast(name, "Friend request is pending")));
                    else actions.add(send("Add", "friend.request", "name", name));
                    rows.add(new Row(name, status, statusColor(status), actions));
                }
            }
            case 1 -> {
                for (JsonElement e : FriendMod.array("friends")) {
                    JsonObject f = e.getAsJsonObject();
                    String name = string(f, "name", "Unknown");
                    String status = string(f, "status", "offline");
                    rows.add(new Row(name, status, statusColor(status), List.of(
                            new Action("World", () -> FriendMod.inviteWorld(name)),
                            new Action("Server", () -> FriendMod.inviteServer(name)),
                            send("Remove", "friend.remove", "name", name),
                            send("Block", "block", "name", name))));
                }
            }
            case 2 -> {
                for (JsonElement e : FriendMod.array("requests")) {
                    String name = e.getAsString();
                    rows.add(new Row(name, "Friend request", WHITE, List.of(
                            send("Accept", "friend.accept", "name", name),
                            send("Deny", "friend.decline", "name", name))));
                }
            }
            case 3 -> {
                for (JsonElement e : FriendMod.array("invites")) {
                    JsonObject invite = e.getAsJsonObject();
                    String name = string(invite, "from", "Unknown");
                    String id = string(invite, "id", "");
                    String kind = string(invite, "kind", "world");
                    rows.add(new Row(name, kind + " invite", WHITE, List.of(
                            new Action("Accept", () -> FriendMod.accept(id)),
                            send("Deny", "invite.decline", "id", id))));
                }
            }
            case 4 -> {
                for (JsonElement e : FriendMod.array("blocked")) {
                    String name = e.getAsString();
                    rows.add(new Row(name, "Blocked", GRAY, List.of(
                            send("Unblock", "unblock", "name", name))));
                }
            }
            default -> {
                boolean on = Boolean.parseBoolean(FriendMod.config.getProperty("notifications", "true"));
                rows.add(new Row("Online/offline notifications", on ? "Enabled" : "Disabled", WHITE,
                        List.of(new Action(on ? "ON" : "OFF", () -> {
                            FriendMod.config.setProperty("notifications", Boolean.toString(!on));
                            FriendMod.save();
                            clearAndInit();
                        }))));
                rows.add(new Row("Account", "Private credentials stay on this device", WHITE,
                        List.of(new Action("Log out", () -> {
                            FriendMod.logout();
                            client.setScreen(new LoginScreen(parent));
                        }))));
            }
        }
        return rows;
    }

    private static List<JsonObject> objects(com.google.gson.JsonArray array) {
        List<JsonObject> result = new ArrayList<>();
        for (JsonElement element : array) result.add(element.getAsJsonObject());
        return result;
    }

    private static String string(JsonObject object, String key, String fallback) {
        return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : fallback;
    }

    private static boolean bool(JsonObject object, String key) {
        return object.has(key) && object.get(key).getAsBoolean();
    }

    @Override public void close() {
        client.setScreen(parent);
    }

    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer,
                FriendMod.connected() ? "ADD FRIEND - Minecraft Mod" : "Reconnecting to FRIEND online...",
                width / 2, 8, GREEN);

        int top = tab == 0 ? 82 : 58;
        int x = left();
        for (int i = 0; i < shown.size(); i++) {
            Row row = shown.get(i);
            int y = top + i * 34;
            context.fill(x, y, x + 25, y + 25, 0xFF17243A);
            SkinLookup.draw(context, row.name(), x + 3, y + 2, 20);
            int room = Math.max(55, panelWidth() - row.actions().size() * 60 - 36);
            context.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(row.name(), room),
                    x + 31, y + 1, WHITE);
            context.drawTextWithShadow(textRenderer, row.status(), x + 31, y + 15,
                    row.color());
        }

        if (shown.isEmpty()) {
            String message = tab == 0
                    ? (FriendMod.searchQuery.isEmpty()
                        ? "No registered players yet. Share the mod and ask players to register."
                        : "No player found. Check the username and try again.")
                    : "Nothing here yet";
            context.drawCenteredTextWithShadow(textRenderer, message, width / 2, top + 18, GRAY);
        }
        if (tab == 0) {
            context.drawCenteredTextWithShadow(textRenderer,
                    "Only registered FRIEND online accounts appear here. Downloads are not tracked.",
                    width / 2, height - 43, GRAY);
        }
    }
}
