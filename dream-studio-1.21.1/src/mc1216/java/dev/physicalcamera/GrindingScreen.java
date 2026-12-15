package dev.physicalcamera;

import java.lang.invoke.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.world.inventory.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

public final class GrindingScreen extends AbstractContainerScreen<GrindingMenu> {
    private static final ResourceLocation TEXTURE=CameraEquipment.id("textures/gui/container/lens_grinding_station.png");

    public GrindingScreen(GrindingMenu menu,Inventory bag,Component title) {
        super(menu,bag,title);
        imageWidth=GrindingMenu.WIDTH; imageHeight=GrindingMenu.HEIGHT;
    }

    @Override protected void init() {
        super.init();
        addRenderableWidget(WorkstationHint.label(font,leftPos+imageWidth-20,topPos+3,"grinding"));
    }

    static void register() {
        MenuScreens.register(GrindingBlock.MENU,GrindingScreen::new);
    }

    private void sprite(GuiGraphics g,int x,int y,int u,int v,int w,int h) {
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, TEXTURE, x, y, u, v, w, h, 256, 256);
    }

    @Override protected void renderBg(GuiGraphics g,float tick,int mx,int my) {
        sprite(g,leftPos,topPos,0,0,GrindingMenu.WIDTH,GrindingMenu.HEIGHT);
        int elapsed = menu.elapsed();
        if (elapsed > 0) {
            sprite(g,leftPos+89,topPos+45,16*((elapsed/2)%8),206,16,5);
            int width = elapsed * 27 / GrindingJob.DURATION;
            if (width > 0) sprite(g,leftPos+118,topPos+57,0,196,width,5);
            sprite(g,leftPos+28,topPos+73,46,196,4,3);
        }
    }

    @Override protected void renderLabels(GuiGraphics g, int mx, int my) {
        g.drawString(font,title,8,6,0xff404040,false);
    }
    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        super.render(g,mx,my,tick);
        renderTooltip(g,mx,my);
    }
}
