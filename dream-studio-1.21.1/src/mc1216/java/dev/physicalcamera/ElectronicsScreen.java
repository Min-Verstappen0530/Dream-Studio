package dev.physicalcamera;

import java.lang.invoke.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.world.inventory.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

public final class ElectronicsScreen extends AbstractContainerScreen<ElectronicsMenu> {
    private static final ResourceLocation TEXTURE=java.util.Objects.requireNonNull(ResourceLocation.tryParse("minecraft:textures/gui/container/crafting_table.png"));
    public ElectronicsScreen(ElectronicsMenu menu,Inventory bag,Component title) {
        super(menu,bag,title);
        titleLabelX=8;
    }
    @Override protected void init() {
        super.init();
        addRenderableWidget(WorkstationHint.label(font,leftPos+imageWidth-20,topPos+3,title.equals(BodyAssemblyBlock.BLOCK.getName()) ? "body" : "electronics"));
    }

    static void register() {
        MenuScreens.register(ElectronicsBlock.MENU,ElectronicsScreen::new);
    }

    @Override protected void renderBg(GuiGraphics g,float tick,int mx,int my) {
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, TEXTURE, leftPos, topPos, 0, 0, 176, 166, 256, 256);
    }
    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        super.render(g,mx,my,tick);
        renderTooltip(g,mx,my);
    }
}
