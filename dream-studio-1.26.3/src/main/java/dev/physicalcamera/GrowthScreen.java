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
public final class GrowthScreen extends AbstractContainerScreen<GrowthMenu> {
    private static final Identifier TEXTURE=Identifier.fromNamespaceAndPath("physical_camera","textures/gui/container/crystal_growth_furnace.png");

    public GrowthScreen(GrowthMenu menu,Inventory bag,Component title) {
        super(menu,bag,title,GrowthMenu.WIDTH,GrowthMenu.HEIGHT);
    }

    @Override protected void init() {
        super.init();
        addRenderableWidget(WorkstationHint.label(font,leftPos+imageWidth-20,topPos+3,"growth"));
    }

    static void register() {
        try {
            var lookup=MethodHandles.privateLookupIn(MenuScreens.class,MethodHandles.lookup());
            var factory=Class.forName(MenuScreens.class.getName()+"$ScreenConstructor");
            var signature=MethodType.methodType(void.class,GrowthMenu.class,Inventory.class,Component.class);
            var constructor=lookup.findConstructor(GrowthScreen.class,signature);
            var site=LambdaMetafactory.metafactory(lookup,"create",MethodType.methodType(factory),
                    MethodType.methodType(Screen.class,AbstractContainerMenu.class,Inventory.class,Component.class),constructor,constructor.type());
            lookup.findStatic(MenuScreens.class,"register",MethodType.methodType(void.class,MenuType.class,factory))
                    .invoke(GrowthBlock.MENU,site.getTarget().invoke());
        } catch(Throwable e) { throw new IllegalStateException("Growth furnace screen registration failed",e); }
    }

    private void sprite(GuiGraphicsExtractor g,int x,int y,int u,int v,int w,int h) {
        g.blit(RenderPipelines.GUI_TEXTURED,TEXTURE,x,y,u,v,w,h,256,256);
    }

    @Override public void extractBackground(GuiGraphicsExtractor g,int mx,int my,float tick) {
        super.extractBackground(g,mx,my,tick);
        sprite(g,leftPos,topPos,0,0,224,238);
        int x=leftPos,y=topPos,percent=menu.progress(),kind=menu.preview();
        boolean hot=menu.fuel()>0 && (menu.bath(0)+menu.bath(1)+menu.bath(2)>0 || menu.program()!=0);
        if (hot) {
            int frame=(int)((minecraft.level.getGameTime()/3)%8);
            sprite(g,x+23,y+68,12*frame,242,12,4);
            for (int i=1;i<7;i++) sprite(g,x+23+12*i,y+68,12*((frame+i)%8),242,12,4);
        }
        if (menu.program()!=0 || menu.eject()>0) {
            if (menu.eject()>0) kind=menu.getSlot(GrowthMenu.OUT).getItem().is(GlassMaterials.QUARTZ) ? 1 : 2;
            int height=4+percent*31/100;
            int top=68-height-(menu.eject()>0 ? 3 : 0);
            g.fill(x+63,y+28,x+66,y+top,0xffa4adac);
            g.fill(x+60,y+top-2,x+69,y+top+1,0xff747e80);
            int w=2+Math.min(6,percent/6);
            for(int row=0;row<height;row++) {
                int r=Math.min(w,Math.min(2+row/2,2+(height-row)*2));
                g.fill(x+64-r,y+top+row,x+65+r,y+top+row+1,kind==1?0xff9baaba:0xff4b9bba);
                g.fill(x+65-r,y+top+row,x+64+Math.max(1,r/3),y+top+row+1,kind==1?0xffe6ece9:0xff9cdddf);
            }
        }
        String status;
        if (menu.program()==0 && percent==100) status="done";
        else if (kind==0) status="pool";
        else if (!GrowthJob.hasSpace(menu.getSlot(GrowthMenu.OUT).getItem(),kind)) status="clear";
        else if (menu.fuel()==0) status="fuel";
        else status=menu.enough(kind) ? "pull" : "feed";
        g.centeredText(font,tr(status),x+177,y+35,0xff444444);
        if (menu.program()!=0 && menu.ticks()>0) g.fill(x+145,y+118,x+145+64*menu.ticks()/100,y+119,0xffce995a);
        g.centeredText(font,percent+"%",x+177,y+95,0xff444444);
        if (menu.fuel()>0) g.fill(x+81,y+134-(int)Math.ceil(13.0*menu.fuel()/GrowthJob.BUCKET_HEAT),x+84,y+134,0xffefa344);
        if (percent>0) g.fill(x+145,y+114,x+145+64*percent/100,y+117,0xff639b9b);
    }
    private Component tr(String key) { return Component.translatable("screen.physical_camera.growth."+key); }
    @Override protected void extractLabels(GuiGraphicsExtractor g, int mx, int my) {
        g.text(font,title,8,6,0xff404040,false);
    }
}
