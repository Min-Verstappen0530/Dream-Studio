package dev.physicalcamera;

import java.lang.invoke.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.world.inventory.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

public final class CoatingScreen extends AbstractContainerScreen<CoatingMenu> {
    private static final ResourceLocation TEXTURE=CameraEquipment.id("textures/gui/container/high_temperature_coater.png");

    public CoatingScreen(CoatingMenu menu,Inventory bag,Component title) {
        super(menu,bag,title);
        imageWidth=CoatingMenu.WIDTH; imageHeight=CoatingMenu.HEIGHT;
    }

    static void register() {
        MenuScreens.register(CoatingBlock.MENU,CoatingScreen::new);
    }

    private static final ResourceLocation FIRE_RING = CameraEquipment.id("textures/gui/container/coater_fire_ring.png");

    private void sprite(GuiGraphics g,int x,int y,int u,int v,int w,int h) {
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, TEXTURE, x, y, u, v, w, h, 256, 256);
    }

    @Override protected void renderBg(GuiGraphics g,float tick,int mx,int my) {
        sprite(g,leftPos,topPos,0,0,224,238);
        if (menu.running()) {
            int frame = ((CoatingJob.DURATION - menu.remaining()) / 3) % 16;
            int size = 116;
            g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, FIRE_RING, leftPos+12, topPos+18, (frame%4)*size, (frame/4)*size, size, size, 4*size, 4*size);
            int fill = 62 * (CoatingJob.DURATION - menu.remaining()) / CoatingJob.DURATION;
            g.fill(leftPos+142, topPos+74, leftPos+142+fill, topPos+78, 0xffffdc76);
        }
    }

    private net.minecraft.client.gui.components.Button control;
    private Component tr(String key, Object... args) {
        return Component.translatable("screen.physical_camera.coater."+key, args);
    }
    @Override protected void init() {
        super.init();
        addRenderableWidget(WorkstationHint.label(font,leftPos+imageWidth-20,topPos+3,"coating"));
        control = addRenderableWidget(net.minecraft.client.gui.components.Button.builder(tr("start"), b ->
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId, menu.running() ? CoatingMenu.STOP : CoatingMenu.START))
                .bounds(leftPos+141, topPos+97, 64, 20).build());
        refresh();
    }
    private void refresh() {
        control.setMessage(tr(menu.running() ? "stop" : "start"));
        control.active = menu.running() || menu.canStart();
    }
    @Override protected void containerTick() {
        super.containerTick();
        refresh();
    }
    @Override protected void renderLabels(GuiGraphics g, int mx, int my) {
        g.drawString(font,title,8,6,0xff404040,false);
    }
    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        super.render(g,mx,my,tick);
        renderTooltip(g,mx,my);
    }
}
