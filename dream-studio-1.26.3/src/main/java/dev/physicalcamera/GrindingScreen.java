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
public final class GrindingScreen extends AbstractContainerScreen<GrindingMenu> {
    private static final Identifier TEXTURE=Identifier.fromNamespaceAndPath("physical_camera","textures/gui/container/lens_grinding_station.png");

    public GrindingScreen(GrindingMenu menu,Inventory bag,Component title) {
        super(menu,bag,title,GrindingMenu.WIDTH,GrindingMenu.HEIGHT);
    }

    @Override protected void init() {
        super.init();
        addRenderableWidget(WorkstationHint.label(font,leftPos+imageWidth-20,topPos+3,"grinding"));
    }

    static void register() {
        try {
            var lookup=MethodHandles.privateLookupIn(MenuScreens.class,MethodHandles.lookup());
            var factory=Class.forName(MenuScreens.class.getName()+"$ScreenConstructor");
            var signature=MethodType.methodType(void.class,GrindingMenu.class,Inventory.class,Component.class);
            var constructor=lookup.findConstructor(GrindingScreen.class,signature);
            var site=LambdaMetafactory.metafactory(lookup,"create",MethodType.methodType(factory),
                    MethodType.methodType(Screen.class,AbstractContainerMenu.class,Inventory.class,Component.class),constructor,constructor.type());
            lookup.findStatic(MenuScreens.class,"register",MethodType.methodType(void.class,MenuType.class,factory))
                    .invoke(GrindingBlock.MENU,site.getTarget().invoke());
        } catch(Throwable e) { throw new IllegalStateException("Grinder screen registration failed",e); }
    }

    private void sprite(GuiGraphicsExtractor g,int x,int y,int u,int v,int w,int h) {
        g.blit(RenderPipelines.GUI_TEXTURED,TEXTURE,x,y,u,v,w,h,256,256);
    }

    @Override public void extractBackground(GuiGraphicsExtractor g,int mx,int my,float tick) {
        super.extractBackground(g,mx,my,tick);
        sprite(g,leftPos,topPos,0,0,GrindingMenu.WIDTH,GrindingMenu.HEIGHT);
        int elapsed = menu.elapsed();
        if (elapsed > 0) {
            sprite(g,leftPos+89,topPos+45,16*((elapsed/2)%8),206,16,5);
            int width = elapsed * 27 / GrindingJob.DURATION;
            if (width > 0) sprite(g,leftPos+118,topPos+57,0,196,width,5);
            sprite(g,leftPos+28,topPos+73,46,196,4,3);
        }
    }

    @Override protected void extractLabels(GuiGraphicsExtractor g, int mx, int my) {
        g.text(font,title,8,6,0xff404040,false);
    }
}
