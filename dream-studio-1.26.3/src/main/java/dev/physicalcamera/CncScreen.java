package dev.physicalcamera;

import com.mojang.blaze3d.platform.InputConstants;
import java.lang.invoke.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;

public final class CncScreen extends AbstractContainerScreen<CncMenu> {
    private static final int W=CncMenu.WIDTH,H=CncMenu.HEIGHT,ROWS=5,ROW_H=19,LIST_Y=32;
    private static final int FRAME=0xffc6c6c6,PANEL=0xffb4b4b4,WELL=0xff8b8b8b,INK=0xff242424,
            MUTED=0xff404040,GREEN=0xff80ff20,DARK=0xff404040;
    private net.minecraft.client.gui.components.Button start;
    @Override protected void init() {
        super.init();
        addRenderableWidget(WorkstationHint.label(font,leftPos+imageWidth-20,topPos+3,"cnc"));
        start=addRenderableWidget(net.minecraft.client.gui.components.Button.builder(tr("start"),b->
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId,CncJob.START+menu.selected()))
                .bounds(leftPos+177,topPos+104,64,20).build());
        refresh();
    }
    private void refresh() {
        start.active=menu.canStart();
        String key=!menu.busy() ? "start" : !CncJob.fits(menu.getSlot(CncMenu.OUT).getItem(),menu.selected())
                ? "blocked" : menu.charge()==0 ? "no_power" : "working";
        start.setMessage(tr(key));
    }
    @Override protected void containerTick() { super.containerTick(); refresh(); }
    private int first;
    private boolean dragging;
    public CncScreen(CncMenu menu,Inventory bag,Component title) {
        super(menu,bag,title,W,H);
    }
    static void register() {
        try {
            var lookup=MethodHandles.privateLookupIn(MenuScreens.class,MethodHandles.lookup());
            var factory=Class.forName(MenuScreens.class.getName()+"$ScreenConstructor");
            var signature=MethodType.methodType(void.class,CncMenu.class,Inventory.class,Component.class);
            var constructor=lookup.findConstructor(CncScreen.class,signature);
            var site=LambdaMetafactory.metafactory(lookup,"create",MethodType.methodType(factory),
                    MethodType.methodType(Screen.class,AbstractContainerMenu.class,Inventory.class,Component.class),constructor,constructor.type());
            lookup.findStatic(MenuScreens.class,"register",MethodType.methodType(void.class,MenuType.class,factory))
                    .invoke(CncBlock.MENU,site.getTarget().invoke());
        } catch(Throwable e) { throw new IllegalStateException("CNC screen registration failed",e); }
    }
    private static Component tr(String key,Object... args) {
        return Component.translatable("screen.physical_camera.cnc."+key,args);
    }
    private static void rect(GuiGraphicsExtractor g,int x,int y,int w,int h,int c) { g.fill(x,y,x+w,y+h,c); }
    private static void well(GuiGraphicsExtractor g,int x,int y) {
        rect(g,x-1,y-1,18,18,0xffffffff); rect(g,x-1,y-1,17,17,0xff373737); rect(g,x,y,16,16,WELL);
    }
    private void label(GuiGraphicsExtractor g,Component s,int x,int y,int color) { g.text(font,s,x,y,color,false); }
    @Override protected void extractLabels(GuiGraphicsExtractor g,int mx,int my) {}
    @Override public void extractBackground(GuiGraphicsExtractor g,int mx,int my,float partial) {
        super.extractBackground(g,mx,my,partial);
        int x=leftPos,y=topPos;
        rect(g,x,y,W,H,0xff000000); rect(g,x+1,y+1,W-2,H-2,0xff555555); rect(g,x+2,y+2,W-4,H-4,FRAME);
        rect(g,x+2,y+2,W-5,2,0xffffffff); rect(g,x+2,y+2,2,H-5,0xffffffff);
        rect(g,x+W-4,y+4,2,H-6,0xff555555); rect(g,x+4,y+H-4,W-6,2,0xff555555);
        label(g,title,x+14,y+5,INK);
        rect(g,x+6,y+19,107,112,PANEL); rect(g,x+116,y+19,131,112,PANEL);
        label(g,tr("operations"),x+10,y+21,MUTED);
        int max=maxScroll();
        for (int row=0;row<ROWS && first+row<CncJob.PRODUCT_COUNT;row++) {
            int i=first+row,ry=y+LIST_Y+row*ROW_H;
            ItemStack item=CncJob.result(i);
            boolean chosen=menu.selected()==i, hover=over(mx,my,8,ry-y,98,ROW_H-1);
            rect(g,x+8,ry,98,ROW_H-1,chosen?0xffe5e5e5:hover?0xffc2c2c2:0xffa8a8a8);
            if (chosen) rect(g,x+8,ry,2,ROW_H-1,0xff555555);
            g.fakeItem(item,x+11,ry+1);
            g.text(font,font.plainSubstrByWidth(item.getHoverName().getString(),75),x+30,ry+5,chosen?INK:MUTED,false);
            if (hover) g.setTooltipForNextFrame(item.getHoverName(),mx,my);
        }
        if (max>0) {
            rect(g,x+108,y+LIST_Y,3,ROWS*ROW_H,WELL);
            int thumbY=y+LIST_Y+first*60/max;
            rect(g,x+107,thumbY,5,35,DARK);
            rect(g,x+107,thumbY,4,34,0xffffffff);
            rect(g,x+108,thumbY+1,3,33,FRAME);
        }
        int product=menu.selected(),total=CncJob.duration(product);
        label(g,CncJob.result(product).getHoverName(),x+122,y+23,INK);
        rect(g,x+121,y+36,120,1,0xff909090);
        rect(g,x+251,y+48,47,44,0xff737373);
        rect(g,x+251,y+48,46,43,0xffececec);
        rect(g,x+252,y+49,45,42,PANEL);
        for(int i=0;i<CncMenu.SLOTS;i++) {
            var slot=menu.getSlot(i);
            if (i==CncMenu.INPUT) {
                var required = new ItemStack(net.minecraft.world.item.Items.IRON_BLOCK,CncJob.cost(product));
                var count = Component.literal(Integer.toString(required.getCount()));
                int left = slot.x+8-(17+font.width(count))/2;
                int sx=x+left, sy=y+39;
                g.fakeItem(required,sx,sy);
                label(g,count,sx+17,sy+5,MUTED);
                if (over(mx,my,left,39,17+font.width(count),16)) g.setTooltipForNextFrame(required.getHoverName(),mx,my);
            } else if (i==CncMenu.OUT) {
                Component name=tr("output");
                label(g,name,x+slot.x+8-font.width(name)/2,y+44,MUTED);
            }
            if(i==CncMenu.OUT) rect(g,x+slot.x-3,y+slot.y-3,22,22,DARK);
            well(g,x+slot.x,y+slot.y);
        }
        rect(g,x+284,y+59,4,18,DARK);
        int power=(menu.charge()*16+CncJob.CHARGE_TICKS-1)/CncJob.CHARGE_TICKS;
        rect(g,x+285,y+76-power,2,power,0xffc34b3f);
        if (menu.busy() && !menu.getSlot(CncMenu.OUT).hasItem()) ring(g,x+215,y+59);
        rect(g,x+122,y+87,120,6,DARK);
        rect(g,x+123,y+88,118,4,WELL);
        int filled=118*menu.elapsed()/total;
        if (filled>0) rect(g,x+123,y+88,filled,4,0xff80ac68);
        rect(g,x+121,y+100,120,1,0xff808080);
        label(g,tr("yield",CncJob.result(product).getCount()),x+123,y+104,INK);
        String detail=tr("duration",(total-menu.elapsed()+19)/20).getString();
        if (menu.busy()) detail+="  "+(100*menu.elapsed()/total)+"%";
        g.text(font,detail,x+123,y+117,MUTED,false);
        label(g,playerInventoryTitle,x+71,y+136,MUTED);
        for(int i=CncMenu.OUT+1;i<menu.slots.size();i++) { var slot=menu.getSlot(i); well(g,x+slot.x,y+slot.y); }
    }
    private void ring(GuiGraphicsExtractor g,int x,int y) {
        int elapsed=menu.elapsed(), bright=(elapsed/2)%12;
        for (int i=0;i<12;i++) {
            double a=i*Math.PI/6-Math.PI/2;
            int shade=Math.floorMod(bright-i,12);
            int c=shade==0?0xffe8ffb0:shade<3?GREEN:shade<6?0xff64b520:0xff405137;
            rect(g,x+7+(int)Math.round(6*Math.cos(a)),y+7+(int)Math.round(6*Math.sin(a)),2,2,c);
        }
        int filled=6*elapsed/Math.max(1,CncJob.duration(menu.selected()));
        rect(g,x+5,y+7,6,2,0xff545454);
        if(filled>0) rect(g,x+5,y+7,filled,2,GREEN);
    }
    private boolean over(double mx,double my,int x,int y,int w,int h) {
        return mx>=leftPos+x && my>=topPos+y && mx<leftPos+x+w && my<topPos+y+h;
    }
    private static int maxScroll() { return Math.max(0,CncJob.PRODUCT_COUNT-ROWS); }
    private void scrollTo(double my) {
        int max=maxScroll();
        first=Math.clamp((int)Math.round((my-topPos-LIST_Y-17.5)*max/60.0),0,max);
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if(maxScroll()>0 && dy!=0 && over(mx,my,6,LIST_Y,107,ROWS*ROW_H)) {
            first=Math.clamp(first-(int)Math.signum(dy),0,maxScroll()); return true;
        }
        return super.mouseScrolled(mx,my,dx,dy);
    }
    @Override public boolean mouseDragged(MouseButtonEvent event,double dx,double dy) {
        if(dragging) { scrollTo(event.y()); return true; }
        return super.mouseDragged(event,dx,dy);
    }
    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if(dragging) { dragging=false; return true; }
        return super.mouseReleased(event);
    }
    @Override public boolean mouseClicked(MouseButtonEvent event,boolean twice) {
        double mx=event.x(),my=event.y();
        if(event.button()==InputConstants.MOUSE_BUTTON_LEFT && maxScroll()>0 && over(mx,my,106,LIST_Y,7,ROWS*ROW_H)) {
            dragging=true; scrollTo(my); return true;
        }
        if(event.button()==InputConstants.MOUSE_BUTTON_LEFT && over(mx,my,8,LIST_Y,98,ROWS*ROW_H)) {
            int choice=first+((int)my-topPos-LIST_Y)/ROW_H;
            if(!menu.busy() && choice<CncJob.PRODUCT_COUNT)
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId,choice);
            return true;
        }
        if(event.button()==InputConstants.MOUSE_BUTTON_LEFT && over(mx,my,start.getX()-leftPos,start.getY()-topPos,start.getWidth(),start.getHeight())) {
            if(start.active) minecraft.gameMode.handleInventoryButtonClick(menu.containerId,CncJob.START+menu.selected());
            return true;
        }
        return super.mouseClicked(event,twice);
    }
}

