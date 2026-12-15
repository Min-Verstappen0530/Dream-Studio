package dev.physicalcamera;

import java.lang.invoke.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.world.inventory.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

public final class CastingScreen extends AbstractContainerScreen<CastingMenu> {
    private static final ResourceLocation TEXTURE=CameraEquipment.id("textures/gui/container/lens_casting_station.png");

    private static final ResourceLocation ANIMATION=CameraEquipment.id("textures/gui/container/casting_cycle.png");

    public CastingScreen(CastingMenu menu,Inventory bag,Component title) {
        super(menu,bag,title);
        imageWidth=CastingMenu.WIDTH; imageHeight=CastingMenu.HEIGHT;
    }

    @Override protected void init() {
        super.init();
        addRenderableWidget(WorkstationHint.label(font,leftPos+imageWidth-20,topPos+3,"casting"));
    }

    static void register() {
        MenuScreens.register(CastingBlock.MENU,CastingScreen::new);
    }

    private void sprite(GuiGraphics g,int x,int y,int u,int v,int w,int h) {
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, TEXTURE, x, y, u, v, w, h, 256, 256);
    }

    @Override protected void renderBg(GuiGraphics g,float tick,int mx,int my) {
        sprite(g,leftPos,topPos,0,0,CastingMenu.WIDTH,CastingMenu.HEIGHT);
        int elapsed=menu.elapsed();
        boolean active=elapsed>0 && (menu.fuel()>0 || elapsed>=CastingJob.POURED);
        int phase=active ? CastingJob.stage(elapsed)-1 : 0;
        int frame=active ? (elapsed/3)%8 : 0;
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, ANIMATION, leftPos+75, topPos+30, frame*76, phase*56, 76, 56, 608, 224);
        int progress=elapsed*76/CastingJob.DURATION;
        if (progress>0) sprite(g,leftPos+75,topPos+94,0,218,progress,5);
        int heat=(menu.fuel()*12+CastingJob.BUCKET_HEAT-1)/CastingJob.BUCKET_HEAT;
        if (heat>0) sprite(g,leftPos+64,topPos+105-heat,78,230-heat,3,heat);
    }

    @Override protected void renderLabels(GuiGraphics g, int mx, int my) {
        g.drawString(font,title,8,6,0xff404040,false);
    }
    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        super.render(g,mx,my,tick);
        renderTooltip(g,mx,my);
    }
}
