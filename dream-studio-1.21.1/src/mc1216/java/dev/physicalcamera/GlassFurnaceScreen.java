package dev.physicalcamera;

import java.lang.invoke.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.world.inventory.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

public final class GlassFurnaceScreen extends AbstractContainerScreen<GlassFurnaceMenu> {
    private static final ResourceLocation TEXTURE=CameraEquipment.id("textures/gui/container/optical_glass_furnace.png");

    public GlassFurnaceScreen(GlassFurnaceMenu menu,Inventory bag,Component title) {
        super(menu,bag,title);
        imageWidth=GlassFurnaceMenu.WIDTH; imageHeight=GlassFurnaceMenu.HEIGHT;
    }

    @Override protected void init() {
        super.init();
        addRenderableWidget(WorkstationHint.label(font,leftPos+imageWidth-20,topPos+3,"glassfurnace"));
    }

    static void register() {
        MenuScreens.register(GlassFurnaceBlock.MENU,GlassFurnaceScreen::new);
    }

    private void sprite(GuiGraphics g,int x,int y,int u,int v,int w,int h) {
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, TEXTURE, x, y, u, v, w, h, 256, 256);
    }

    @Override protected void renderBg(GuiGraphics g,float tick,int mx,int my) {
        sprite(g,leftPos,topPos,0,0,224,218);
        int fuel=menu.percent(0);
        if (fuel>0) {
            int h=(fuel*14+99)/100;
            sprite(g,leftPos+81,topPos+107-h,0,238-h,14,h);
            for (int y=35;y<71;y+=5) {
                g.fill(leftPos+20,topPos+y,leftPos+22,topPos+y+2,0xffe7a05f);
                g.fill(leftPos+100,topPos+y,leftPos+102,topPos+y+2,0xffe7a05f);
            }
        }
        int lit=(menu.percent(1)*12)/100;
        if(lit>0) sprite(g,leftPos+140,topPos+36,16,224,4*lit-1,4);
    }

    static void drawProcessLabels(GuiGraphics g,net.minecraft.client.gui.Font font,int x,int y) {
        var fuel = Component.translatable("screen.physical_camera.glass_furnace.fuel");
        var output = Component.translatable("screen.physical_camera.glass_furnace.output");
        g.drawString(font,fuel,x+GlassFurnaceMenu.FUEL_X-5-font.width(fuel),y+GlassFurnaceMenu.FUEL_Y+4,0xff404040,false);
        g.drawString(font,output,x+GlassFurnaceMenu.OUTPUT_X+8-font.width(output)/2,y+GlassFurnaceMenu.OUTPUT_Y-17,0xff404040,false);
    }

    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {
        g.drawString(font,title,8,6,0xff404040,false);
        drawProcessLabels(g,font,0,0);
        g.drawString(font,playerInventoryTitle,32,125,0xff404040,false);
    }
    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        super.render(g,mx,my,tick);
        renderTooltip(g,mx,my);
    }
}
