package dev.physicalcamera;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

final class WorkstationHint {
    static StringWidget label(Font font, int x, int y, String station) {
        var hint = new StringWidget(x,y,16,13,Component.literal("[?]").withStyle(net.minecraft.ChatFormatting.DARK_GRAY),font);
        hint.setTooltip(Tooltip.create(Component.translatable("screen.physical_camera.help."+station)));
        return hint;
    }
}
