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
public final class PrinterScreen extends AbstractContainerScreen<PrinterMenu> {
    private static final Identifier TEXTURE=Identifier.fromNamespaceAndPath("physical_camera","textures/gui/container/photo_printer.png");

    public PrinterScreen(PrinterMenu menu,Inventory bag,Component title) {
        super(menu,bag,title,PrinterMenu.WIDTH,PrinterMenu.HEIGHT);
    }

    static void register() {
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(PrinterNetwork.Page.TYPE,(page,ctx)->{
            if (ctx.client().gui.screen() instanceof PrinterScreen view && page.menu()==view.menu.containerId) view.page(page);
        });
        try {
            var lookup=MethodHandles.privateLookupIn(MenuScreens.class,MethodHandles.lookup());
            var factory=Class.forName(MenuScreens.class.getName()+"$ScreenConstructor");
            var signature=MethodType.methodType(void.class,PrinterMenu.class,Inventory.class,Component.class);
            var constructor=lookup.findConstructor(PrinterScreen.class,signature);
            var site=LambdaMetafactory.metafactory(lookup,"create",MethodType.methodType(factory),
                    MethodType.methodType(Screen.class,AbstractContainerMenu.class,Inventory.class,Component.class),constructor,constructor.type());
            lookup.findStatic(MenuScreens.class,"register",MethodType.methodType(void.class,MenuType.class,factory))
                    .invoke(PrinterBlock.MENU,site.getTarget().invoke());
        } catch(Throwable e) { throw new IllegalStateException("Printer screen registration failed",e); }
    }

    private void sprite(GuiGraphicsExtractor g,int x,int y,int u,int v,int w,int h) {
        g.blit(RenderPipelines.GUI_TEXTURED,TEXTURE,x,y,u,v,w,h,256,256);
    }

    @Override public void extractBackground(GuiGraphicsExtractor g,int mx,int my,float tick) {
        super.extractBackground(g,mx,my,tick);
        sprite(g,leftPos,topPos,0,0,224,232);
        for (int i=0;i<3;i++) if (!menu.getSlot(i).hasItem())
            sprite(g,leftPos+25+i*32,topPos+127,i*16,232,16,16);
        if (menu.hasCamera() && picture.ready()) {
            picture.draw(g,leftPos+44,topPos+23,136,71);
            var text=(index+1)+"/"+count;
            g.centeredText(font,text,leftPos+194,topPos+73,0xffdfdfdf);
        }
        if (!menu.hasCamera() || !picture.ready() || confirming) {
            String status=!menu.hasCamera() ? "camera" : confirming ? "ask" : (count<0 || count>0 && !picture.ready()) ? "error" : waiting ? "loading" : "empty";
            if (confirming) g.fill(leftPos+45,topPos+49,leftPos+179,topPos+68,0xd8202325);
            g.centeredText(font,tr(status),leftPos+112,topPos+54,0xffeeeeee);
        }
    }

    private final PrinterPicture picture=new PrinterPicture("printer_display");
    private net.minecraft.client.gui.components.Button prev,next,print,delete,yes,no;
    private int ticket,index,count;
    private boolean confirming,waiting=true;
    private Component tr(String key) { return Component.translatable("screen.physical_camera.printer."+key); }
    private net.minecraft.client.gui.components.Button button(Component text,int x,int y,int w,Runnable action) {
        return addRenderableWidget(net.minecraft.client.gui.components.Button.builder(text,b->action.run())
                .bounds(leftPos+x,topPos+y,w,18).build());
    }
    @Override protected void init() {
        super.init();
        addRenderableWidget(WorkstationHint.label(font,leftPos+imageWidth-20,topPos+3,"printer"));
        prev=button(Component.literal("<"),19,50,20,()->act(PrinterMenu.PREVIOUS));
        next=button(Component.literal(">"),185,50,20,()->act(PrinterMenu.NEXT));
        prev.setTooltip(net.minecraft.client.gui.components.Tooltip.create(tr("prev")));
        next.setTooltip(net.minecraft.client.gui.components.Tooltip.create(tr("next")));
        print=button(tr("print"),44,102,65,()->act(PrinterMenu.PRINT));
        delete=button(tr("delete"),115,102,65,()->act(PrinterMenu.ARM));
        yes=button(tr("yes"),44,102,65,()->act(PrinterMenu.DELETE));
        no=button(tr("no"),115,102,65,()->act(PrinterMenu.CANCEL));
        refresh();
    }
    void act(int action) {
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new PrinterNetwork.Command(menu.containerId,ticket,action));
        confirming=action==PrinterMenu.ARM;
        if (action==PrinterMenu.PREVIOUS || action==PrinterMenu.NEXT || action==PrinterMenu.DELETE) waiting=true;
        refresh();
    }
    void page(PrinterNetwork.Page page) {
        ticket=page.ticket(); index=page.index(); count=page.count(); confirming=false; waiting=false;
        picture.clear();
        if (count>0 && page.jpeg().length>0) picture.load(page.jpeg());
        refresh();
    }
    private void refresh() {
        if (print==null) return;
        boolean ready=menu.hasCamera() && count>0 && !waiting;
        prev.active=next.active=ready && count>1 && !confirming;
        print.visible=delete.visible=!confirming;
        print.active=ready && picture.ready() && menu.stocked(); delete.active=ready;
        yes.visible=no.visible=confirming;
        yes.active=no.active=ready;
    }
    @Override protected void containerTick() {
        super.containerTick();
        if (!menu.hasCamera()) confirming=false;
        refresh();
    }
    @Override public void removed() { picture.clear(); super.removed(); }
    @Override protected void extractLabels(GuiGraphicsExtractor g, int mx, int my) {
        g.text(font,title,8,6,0xff404040,false);
    }
}
