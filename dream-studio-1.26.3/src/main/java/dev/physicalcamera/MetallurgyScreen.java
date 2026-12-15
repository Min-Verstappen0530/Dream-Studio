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
public final class MetallurgyScreen extends AbstractContainerScreen<MetallurgyMenu> {
    private static final Identifier TEXTURE=Identifier.fromNamespaceAndPath("physical_camera","textures/gui/container/metallurgy_furnace.png");

    public MetallurgyScreen(MetallurgyMenu menu,Inventory bag,Component title) {
        super(menu,bag,title,MetallurgyMenu.WIDTH,MetallurgyMenu.HEIGHT);
    }

    @Override protected void init() {
        super.init();
        addRenderableWidget(WorkstationHint.label(font,leftPos+imageWidth-20,topPos+3,"metallurgy"));
    }

    static void register() {
        try {
            var lookup=MethodHandles.privateLookupIn(MenuScreens.class,MethodHandles.lookup());
            var factory=Class.forName(MenuScreens.class.getName()+"$ScreenConstructor");
            var signature=MethodType.methodType(void.class,MetallurgyMenu.class,Inventory.class,Component.class);
            var constructor=lookup.findConstructor(MetallurgyScreen.class,signature);
            var site=LambdaMetafactory.metafactory(lookup,"create",MethodType.methodType(factory),
                    MethodType.methodType(Screen.class,AbstractContainerMenu.class,Inventory.class,Component.class),constructor,constructor.type());
            lookup.findStatic(MenuScreens.class,"register",MethodType.methodType(void.class,MenuType.class,factory))
                    .invoke(MetallurgyBlock.MENU,site.getTarget().invoke());
        } catch(Throwable e) { throw new IllegalStateException("Optical workbench screen registration failed",e); }
    }

    private void sprite(GuiGraphicsExtractor g,int x,int y,int u,int v,int w,int h) {
        g.blit(RenderPipelines.GUI_TEXTURED,TEXTURE,x,y,u,v,w,h,256,256);
    }

    @Override public void extractBackground(GuiGraphicsExtractor g,int mx,int my,float tick) {
        super.extractBackground(g,mx,my,tick);
        sprite(g,leftPos,topPos,0,0,224,218);
        int level=menu.tank()*2;
        if (level>0) {
            int top=topPos+97-level;
            g.fill(leftPos+122,top,leftPos+134,topPos+97,0xffa32636);
            g.fill(leftPos+123,top,leftPos+126,topPos+97,0xffd94552);
            g.fill(leftPos+122,top,leftPos+134,top+1,0xffff8991);
        }
        for (int i=1;i<=6;i++) {
            int y=topPos+97-i*10;
            g.fill(leftPos+132,y,leftPos+137,y+1,0xffe1d5ca);
        }
        int progress=menu.elapsed()*46/MetallurgyJob.DURATION;
        if (progress>0) sprite(g,leftPos+158,topPos+85,0,223,progress,4);
        if (menu.fuel()>0) {
            int width=(menu.fuel()*15+MetallurgyJob.BURN_TICKS-1)/MetallurgyJob.BURN_TICKS;
            g.fill(leftPos+39-width,topPos+98,leftPos+39,topPos+101,0xffd99559);
            g.fill(leftPos+77,topPos+98,leftPos+77+width,topPos+101,0xffd99559);
        }
    }
    @Override protected void extractLabels(GuiGraphicsExtractor g,int mx,int my) {
        g.text(font,title,8,6,0xff404040,false);

    }
    
}
