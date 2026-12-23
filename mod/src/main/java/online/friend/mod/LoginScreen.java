package online.friend.mod;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

final class LoginScreen extends Screen {
    private final Screen parent;
    private TextFieldWidget url, user, password;

    LoginScreen(Screen parent) {
        super(Text.literal("ADD FRIEND - Minecraft Mod"));
        this.parent = parent;
    }

    private TextFieldWidget field(int y, String label, String value, int max) {
        TextFieldWidget f = new TextFieldWidget(textRenderer, width / 2 - 100, y, 200, 20, Text.literal(label));
        f.setMaxLength(max);
        f.setText(value);
        f.setPlaceholder(Text.literal(label));
        return addDrawableChild(f);
    }

    @Override protected void init() {
        String oldUrl = url != null ? url.getText() : FriendMod.config.getProperty("backendUrl", "https://");
        String oldUser = user != null ? user.getText() : "";
        String oldPass = password != null ? password.getText() : "";
        url = field(50, "WebSocket Backend URL", oldUrl, 200);
        user = field(76, "Minecraft Username", oldUser, 16);
        password = field(102, "FRIEND online Account Password", oldPass, 128);
        Mask.apply(password);
        button("Log in", width / 2 - 100, false);
        button("Register", width / 2 + 2, true);
        addDrawableChild(ButtonWidget.builder(Text.literal("Back"), b -> close())
                .dimensions(width / 2 - 100, 156, 200, 20).build());
    }

    private void button(String label, int x, boolean register) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label),
                b -> FriendMod.login(register, url.getText(), user.getText(), password.getText()))
                .dimensions(x, 132, 98, 20).build());
    }

    void done() { client.setScreen(new FriendsScreen(parent)); }

    @Override public void close() { client.setScreen(parent); }

    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 24, 0xFF55FF55);
    }
}
