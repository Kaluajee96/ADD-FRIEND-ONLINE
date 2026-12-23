package online.friend.mod;

import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Style;

final class Mask {
    static void apply(TextFieldWidget field) {
        field.setRenderTextProvider((text, start) -> OrderedText.styledForwardsVisitedString("*".repeat(text.length()), Style.EMPTY));
    }
}
