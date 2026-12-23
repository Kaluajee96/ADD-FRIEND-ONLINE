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
    private record Row(String text, int color, List<Action> actions) { }

    private static final String[] TABS = {"Friends", "Requests", "Invites", "Search", "Blocked", "Settings"};
    private static final int WHITE = 0xFFFFFFFF, GREEN = 0xFF55FF55, GRAY = 0xFFAAAAAA, YELLOW = 0xFFFFFF55;
    private final Screen parent;
    private final List<Row> shown = new ArrayList<>();
    private TextFieldWidget input;
    private int tab, page;

    FriendsScreen(Screen parent) {
        super(Text.literal("FRIEND online"));
        this.parent = parent;
    }

    void rebuild() {
        boolean typing = input != null && input.isFocused();
        clearAndInit();
        if (typing && tab == 3) setFocused(input);
    }

    private ButtonWidget button(String label, int x, int y, int w, Runnable run) {
        return addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> run.run()).dimensions(x, y, w, 20).build());
    }

    private int left() { return Math.max(4, width / 2 - 180); }

    @Override protected void init() {
        int w = Math.min(360, width - 8), x = left();
        for (int i = 0; i < TABS.length; i++) {
            int t = i;
            button(TABS[i], x + i * w / TABS.length, 24, w / TABS.length - 2, () -> { tab = t; page = 0; clearAndInit(); })
                    .active = tab != i;
        }
        List<Row> rows = rows();
        int top = 50;
        if (tab == 3) {
            String old = input == null ? "" : input.getText();
            input = addDrawableChild(new TextFieldWidget(textRenderer, x, top, w - 84, 20, Text.literal("Username")));
            input.setMaxLength(16);
            input.setText(old);
            button("Search", x + w - 80, top, 80, () -> FriendMod.client.send("search", "query", input.getText()));
            top += 24;
        }
        int perPage = Math.max(1, (height - top - 34) / 24);
        page = Math.min(page, Math.max(0, (rows.size() - 1) / perPage));
        shown.clear();
        for (int i = page * perPage; i < Math.min(rows.size(), (page + 1) * perPage); i++) {
            Row row = rows.get(i);
            int bx = x + w;
            for (int a = row.actions().size() - 1; a >= 0; a--) {
                bx -= 54;
                button(row.actions().get(a).label(), bx, top + shown.size() * 24, 52, row.actions().get(a).run());
            }
            shown.add(row);
        }
        button("<", x, height - 26, 20, () -> { page = Math.max(0, page - 1); clearAndInit(); });
        button(">", x + 22, height - 26, 20, () -> { page++; clearAndInit(); });
        button("Done", x + w - 80, height - 26, 80, this::close);
    }

    private static Action send(String label, String type, String key, String value) {
        return new Action(label, () -> FriendMod.client.send(type, key, value));
    }

    private List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        switch (tab) {
            case 0 -> {
                for (JsonElement e : FriendMod.array("friends")) {
                    JsonObject f = e.getAsJsonObject();
                    String n = f.get("name").getAsString(), s = f.get("status").getAsString();
                    int color = s.equals("offline") ? GRAY : s.equals("in-game") ? YELLOW : GREEN;
                    rows.add(new Row(n + " - " + s, color, List.of(
                            new Action("World", () -> FriendMod.inviteWorld(n)),
                            new Action("Server", () -> FriendMod.inviteServer(n)),
                            send("Remove", "friend.remove", "name", n), send("Block", "block", "name", n))));
                }
            }
            case 1 -> {
                for (JsonElement e : FriendMod.array("requests")) {
                    String n = e.getAsString();
                    rows.add(new Row(n, WHITE, List.of(send("Accept", "friend.accept", "name", n),
                            send("Deny", "friend.decline", "name", n))));
                }
            }
            case 2 -> {
                for (JsonElement e : FriendMod.array("invites")) {
                    JsonObject i = e.getAsJsonObject();
                    String id = i.get("id").getAsString();
                    rows.add(new Row(i.get("from").getAsString() + " - " + i.get("kind").getAsString(), WHITE, List.of(
                            new Action("Accept", () -> FriendMod.accept(id)), send("Deny", "invite.decline", "id", id))));
                }
            }
            case 3 -> FriendMod.searchResults.forEach(n ->
                    rows.add(new Row(n, WHITE, List.of(send("Add", "friend.request", "name", n)))));
            case 4 -> {
                for (JsonElement e : FriendMod.array("blocked")) {
                    String n = e.getAsString();
                    rows.add(new Row(n, GRAY, List.of(send("Unblock", "unblock", "name", n))));
                }
            }
            default -> {
                boolean on = Boolean.parseBoolean(FriendMod.config.getProperty("notifications", "true"));
                rows.add(new Row("Online/offline popups", WHITE, List.of(new Action(on ? "ON" : "OFF", () -> {
                    FriendMod.config.setProperty("notifications", Boolean.toString(!on));
                    FriendMod.save();
                    clearAndInit();
                }))));
                rows.add(new Row("Account", WHITE, List.of(new Action("Log out", () -> {
                    FriendMod.logout();
                    client.setScreen(new LoginScreen(parent));
                }))));
            }
        }
        return rows;
    }

    @Override public void close() { client.setScreen(parent); }

    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, FriendMod.connected() ? "FRIEND online" : "Reconnecting...",
                width / 2, 8, GREEN);
        int top = tab == 3 ? 74 : 50;
        for (int i = 0; i < shown.size(); i++) {
            Row row = shown.get(i);
            int room = Math.min(360, width - 8) - row.actions().size() * 54 - 6;
            context.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(row.text(), room), left(), top + i * 24 + 6, row.color());
        }
        if (shown.isEmpty()) context.drawCenteredTextWithShadow(textRenderer, "Nothing here yet", width / 2, top + 16, GRAY);
    }
}
