package dev.physicalcamera;

import net.minecraft.client.input.MouseButtonEvent;

import java.lang.invoke.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;

public final class OpticalWorkbenchScreen extends AbstractContainerScreen<OpticalWorkbenchMenu> {
    private static final int W=304,H=231,ROWS=5,ROW_H=19,LIST_Y=32;
    private static final int FRAME=0xffc6c6c6,PANEL=0xffb4b4b4,WELL=0xff8b8b8b,INK=0xff242424,
            MUTED=0xff404040,GREEN=0xff80ff20,DARK=0xff404040;
    private int first;
    private boolean dragging;
    public OpticalWorkbenchScreen(OpticalWorkbenchMenu menu,Inventory bag,Component title) {
        super(menu,bag,title);
        imageWidth=W; imageHeight=H;
    }
    @Override protected void init() {
        super.init();
        addRenderableWidget(WorkstationHint.label(font,leftPos+imageWidth-20,topPos+3,"opticalworkbench"));
    }

    static void register() {
        MenuScreens.register(OpticalWorkbench.MENU,OpticalWorkbenchScreen::new);
    }
    private Component hint;
    private ItemStack materialHint=ItemStack.EMPTY;
    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        hint=null;
        materialHint=ItemStack.EMPTY;
        renderBackground(g,mx,my,partial);
        super.render(g,mx,my,partial);
        renderTooltip(g,mx,my);
        if(!materialHint.isEmpty()) g.setTooltipForNextFrame(font,materialHint,mx,my);
        else if(hint!=null) g.setTooltipForNextFrame(font,hint,mx,my);
    }
    private static Component tr(String key,Object... args) {
        return Component.translatable("screen.physical_camera.optical_workbench."+key,args);
    }
    private static void rect(GuiGraphics g,int x,int y,int w,int h,int c) { g.fill(x,y,x+w,y+h,c); }
    private static void well(GuiGraphics g,int x,int y) {
        rect(g,x-1,y-1,18,18,0xffffffff); rect(g,x-1,y-1,17,17,0xff373737); rect(g,x,y,16,16,WELL);
    }
    private void label(GuiGraphics g,Component s,int x,int y,int color) { g.drawString(font,s,x,y,color,false); }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {}
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my) {
        int x=leftPos,y=topPos;
        rect(g,x,y,W,H,0xff000000); rect(g,x+1,y+1,W-2,H-2,0xff555555); rect(g,x+2,y+2,W-4,H-4,FRAME);
        rect(g,x+2,y+2,W-5,2,0xffffffff); rect(g,x+2,y+2,2,H-5,0xffffffff);
        rect(g,x+W-4,y+4,2,H-6,0xff555555); rect(g,x+4,y+H-4,W-6,2,0xff555555);
        label(g,title,x+14,y+5,INK);
        rect(g,x+6,y+19,107,112,PANEL); rect(g,x+116,y+19,182,112,PANEL);
        label(g,tr("catalog"),x+10,y+21,MUTED);
        int max=OpticalRecipe.all.size()-ROWS;
        for(int row=0;row<ROWS;row++) {
            int i=first+row, ry=y+LIST_Y+row*ROW_H;
            var recipe=OpticalRecipe.all.get(i);
            boolean chosen=i==menu.selection();
            rect(g,x+8,ry,98,ROW_H-1,chosen?0xffe5e5e5:0xffa8a8a8);
            if(chosen) rect(g,x+8,ry,2,ROW_H-1,0xff555555);
            g.renderFakeItem(new ItemStack(recipe.lens()),x+11,ry+1);
            g.drawString(font,font.plainSubstrByWidth(recipe.shortName(),76),x+29,ry+5,chosen?INK:MUTED,false);
            if (over(mx,my,8,ry-y,98,ROW_H-1)) hint=new ItemStack(recipe.lens()).getHoverName();
        }
        rect(g,x+108,y+LIST_Y,3,ROWS*ROW_H,WELL);
        rect(g,x+107,y+LIST_Y+first*60/max,5,35,0xff555555);
        rect(g,x+107,y+LIST_Y+first*60/max,4,34,0xffffffff);
        rect(g,x+108,y+LIST_Y+first*60/max+1,3,33,0xffc6c6c6);
        var recipe=menu.recipe();
        g.drawString(font,recipe.shortName(),x+122,y+23,INK,false);
        label(g,tr("materials"),x+122,y+34,MUTED);
        var inputTitle = tr("input");
        label(g,inputTitle,x+OpticalWorkbenchMenu.INPUT_X+35-font.width(inputTitle)/2,y+34,MUTED);
        for(int i=0;i<recipe.materials().size();i++) {
            var need=recipe.materials().get(i).icon();
            int sx=x+122+32*(i%3),sy=y+45+18*(i/3);
            g.renderFakeItem(need,sx,sy);
            g.drawString(font,""+need.getCount(),sx+16,sy+6,DARK,false);
            if(over(mx,my,sx-x,sy-y,30,16))
                materialHint=need;
        }
        for(int i=0;i<OpticalWorkbenchMenu.INPUTS;i++) { var slot=menu.getSlot(i); well(g,x+slot.x,y+slot.y); }
        rect(g,x+121,y+100,172,1,0xff808080);
        var out=menu.getSlot(OpticalWorkbenchMenu.OUT);
        int ox=x+out.x,oy=y+out.y;
        rect(g,ox-3,oy-3,22,22,menu.canStart()||out.hasItem()?DARK:0xffaaaaaa);
        well(g,ox,oy);
        boolean busy=menu.remaining()>0;
        String state=busy?"work":out.hasItem()?"done":menu.canStart()?"start":"load";
        label(g,tr(state),x+123,y+106,INK);
        int seconds=busy?(menu.remaining()+19)/20:recipe.seconds();
        String detail=tr("seconds",seconds).getString();
        if(busy) detail+="  "+(100*(menu.total()-menu.remaining())/Math.max(1,menu.total()))+"%";
        g.drawString(font,detail,x+123,y+119,MUTED,false);
        if (busy) ring(g,ox,oy);
        else if (menu.canStart()) g.renderFakeItem(new ItemStack(recipe.lens()),ox,oy);
        if(!out.hasItem()&&over(mx,my,out.x,out.y,16,16)) hint=tr(state);
        label(g,playerInventoryTitle,x+71,y+136,MUTED);
        for(int i=OpticalWorkbenchMenu.OUT+1;i<menu.slots.size();i++) { var slot=menu.getSlot(i); well(g,x+slot.x,y+slot.y); }
    }
    private void ring(GuiGraphics g,int x,int y) {
        int elapsed=menu.total()-menu.remaining(), bright=(elapsed/2)%12;
        for (int i=0;i<12;i++) {
            double a=i*Math.PI/6-Math.PI/2;
            int shade=Math.floorMod(bright-i,12);
            int c=shade==0?0xffe8ffb0:shade<3?GREEN:shade<6?0xff64b520:0xff405137;
            rect(g,x+7+(int)Math.round(6*Math.cos(a)),y+7+(int)Math.round(6*Math.sin(a)),2,2,c);
        }
        int filled=6*elapsed/Math.max(1,menu.total());
        rect(g,x+5,y+7,6,2,0xff545454);
        if(filled>0) rect(g,x+5,y+7,filled,2,GREEN);
    }
    private boolean over(double mx,double my,int x,int y,int w,int h) {
        return mx>=leftPos+x && my>=topPos+y && mx<leftPos+x+w && my<topPos+y+h;
    }
    private void scrollTo(double my) {
        int max=OpticalRecipe.all.size()-ROWS;
        first=CameraMath.clamp((int)Math.round((my-topPos-LIST_Y-17.5)*max/60.0),0,max);
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if(dy!=0 && over(mx,my,6,LIST_Y,107,ROWS*ROW_H)) {
            first=CameraMath.clamp(first-(int)Math.signum(dy),0,OpticalRecipe.all.size()-ROWS); return true;
        }
        return super.mouseScrolled(mx,my,dx,dy);
    }
    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        double mx = event.x(), my = event.y();
        int button = event.button();
        if(dragging) { scrollTo(my); return true; }
        return super.mouseDragged(event, dx, dy);
    }
    @Override public boolean mouseReleased(MouseButtonEvent event) {
        double mx = event.x(), my = event.y();
        int button = event.button();
        if(dragging) { dragging=false; return true; }
        return super.mouseReleased(event);
    }
    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        int button = event.button();
        if(button==0 && over(mx,my,106,LIST_Y,7,ROWS*ROW_H)) {
            dragging=true; scrollTo(my); return true;
        }
        if(button==0 && over(mx,my,8,LIST_Y,98,ROWS*ROW_H)) {
            if(menu.remaining()==0 && !menu.getSlot(OpticalWorkbenchMenu.OUT).hasItem())
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId,first+((int)my-topPos-LIST_Y)/ROW_H);
            return true;
        }
        if(button==0 && over(mx,my,OpticalWorkbenchMenu.OUT_X,OpticalWorkbenchMenu.OUT_Y,16,16)
                && menu.canStart() && menu.getCarried().isEmpty()) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId,OpticalWorkbenchMenu.START+menu.selection());
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }
}

