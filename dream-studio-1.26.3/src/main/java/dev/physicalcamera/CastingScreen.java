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
public final class CastingScreen extends AbstractContainerScreen<CastingMenu> {
    private static final Identifier TEXTURE=Identifier.fromNamespaceAndPath("physical_camera","textures/gui/container/lens_casting_station.png");

    private static final Identifier ANIMATION=Identifier.fromNamespaceAndPath("physical_camera","textures/gui/container/casting_cycle.png");

    public CastingScreen(CastingMenu menu,Inventory bag,Component title) {
        super(menu,bag,title,CastingMenu.WIDTH,CastingMenu.HEIGHT);
    }

    @Override protected void init() {
        super.init();
        addRenderableWidget(WorkstationHint.label(font,leftPos+imageWidth-20,topPos+3,"casting"));
    }

    static void register() {
        try {
            var lookup=MethodHandles.privateLookupIn(MenuScreens.class,MethodHandles.lookup());
            var factory=Class.forName(MenuScreens.class.getName()+"$ScreenConstructor");
            var signature=MethodType.methodType(void.class,CastingMenu.class,Inventory.class,Component.class);
            var constructor=lookup.findConstructor(CastingScreen.class,signature);
            var site=LambdaMetafactory.metafactory(lookup,"create",MethodType.methodType(factory),
                    MethodType.methodType(Screen.class,AbstractContainerMenu.class,Inventory.class,Component.class),constructor,constructor.type());
            lookup.findStatic(MenuScreens.class,"register",MethodType.methodType(void.class,MenuType.class,factory))
                    .invoke(CastingBlock.MENU,site.getTarget().invoke());
        } catch(Throwable e) { throw new IllegalStateException("Casting screen registration failed",e); }
    }

    private void sprite(GuiGraphicsExtractor g,int x,int y,int u,int v,int w,int h) {
        g.blit(RenderPipelines.GUI_TEXTURED,TEXTURE,x,y,u,v,w,h,256,256);
    }

    @Override public void extractBackground(GuiGraphicsExtractor g,int mx,int my,float tick) {
        super.extractBackground(g,mx,my,tick);
        sprite(g,leftPos,topPos,0,0,CastingMenu.WIDTH,CastingMenu.HEIGHT);
        int elapsed=menu.elapsed();
        boolean active=elapsed>0 && (menu.fuel()>0 || elapsed>=CastingJob.POURED);
        int phase=active ? CastingJob.stage(elapsed)-1 : 0;
        int frame=active ? (elapsed/3)%8 : 0;
        g.blit(RenderPipelines.GUI_TEXTURED,ANIMATION,leftPos+75,topPos+30,frame*76,phase*56,76,56,608,224);
        int progress=elapsed*76/CastingJob.DURATION;
        if (progress>0) sprite(g,leftPos+75,topPos+94,0,218,progress,5);
        int heat=(menu.fuel()*12+CastingJob.BUCKET_HEAT-1)/CastingJob.BUCKET_HEAT;
        if (heat>0) sprite(g,leftPos+64,topPos+105-heat,78,230-heat,3,heat);
    }

    @Override protected void extractLabels(GuiGraphicsExtractor g, int mx, int my) {
        g.text(font,title,8,6,0xff404040,false);
    }
}
