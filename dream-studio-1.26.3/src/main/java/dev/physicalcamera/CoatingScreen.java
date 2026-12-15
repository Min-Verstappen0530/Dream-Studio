package dev.physicalcamera;

import java.lang.invoke.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.world.inventory.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.client.renderer.RenderPipelines;
public final class CoatingScreen extends AbstractContainerScreen<CoatingMenu> {
    private static final Identifier TEXTURE=Identifier.fromNamespaceAndPath("physical_camera","textures/gui/container/high_temperature_coater.png");

    public CoatingScreen(CoatingMenu menu,Inventory bag,Component title) {
        super(menu,bag,title,CoatingMenu.WIDTH,CoatingMenu.HEIGHT);
    }

    static void register() {
        try {
            var lookup=MethodHandles.privateLookupIn(MenuScreens.class,MethodHandles.lookup());
            var factory=Class.forName(MenuScreens.class.getName()+"$ScreenConstructor");
            var signature=MethodType.methodType(void.class,CoatingMenu.class,Inventory.class,Component.class);
            var constructor=lookup.findConstructor(CoatingScreen.class,signature);
            var site=LambdaMetafactory.metafactory(lookup,"create",MethodType.methodType(factory),
                    MethodType.methodType(Screen.class,AbstractContainerMenu.class,Inventory.class,Component.class),constructor,constructor.type());
            lookup.findStatic(MenuScreens.class,"register",MethodType.methodType(void.class,MenuType.class,factory))
                    .invoke(CoatingBlock.MENU,site.getTarget().invoke());
        } catch(Throwable e) { throw new IllegalStateException("Coater screen registration failed",e); }
    }

    private static final Identifier FIRE_RING = Identifier.fromNamespaceAndPath("physical_camera","textures/gui/container/coater_fire_ring.png");

    private void sprite(GuiGraphicsExtractor g,int x,int y,int u,int v,int w,int h) {
        g.blit(RenderPipelines.GUI_TEXTURED,TEXTURE,x,y,u,v,w,h,256,256);
    }

    @Override public void extractBackground(GuiGraphicsExtractor g,int mx,int my,float tick) {
        super.extractBackground(g,mx,my,tick);
        sprite(g,leftPos,topPos,0,0,224,238);
        if (menu.running()) {
            int frame = ((CoatingJob.DURATION - menu.remaining()) / 3) % 16;
            int size = 116;
            g.blit(RenderPipelines.GUI_TEXTURED, FIRE_RING, leftPos+12, topPos+18, (frame%4)*size, (frame/4)*size,
                    size, size, 4*size, 4*size);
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
    @Override protected void extractLabels(GuiGraphicsExtractor g, int mx, int my) {
        g.text(font,title,8,6,0xff404040,false);
    }
}
