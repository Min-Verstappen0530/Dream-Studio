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
public final class ElectronicsScreen extends AbstractContainerScreen<ElectronicsMenu> {
    private static final Identifier TEXTURE=Identifier.fromNamespaceAndPath("minecraft","textures/gui/container/crafting_table.png");
    public ElectronicsScreen(ElectronicsMenu menu,Inventory bag,Component title) {
        super(menu,bag,title,176,166);
        titleLabelX=8;
    }
    @Override protected void init() {
        super.init();
        addRenderableWidget(WorkstationHint.label(font,leftPos+imageWidth-20,topPos+3,title.equals(BodyAssemblyBlock.BLOCK.getName()) ? "body" : "electronics"));
    }

    static void register() {
        try {
            var lookup=MethodHandles.privateLookupIn(MenuScreens.class,MethodHandles.lookup());
            var factory=Class.forName(MenuScreens.class.getName()+"$ScreenConstructor");
            var signature=MethodType.methodType(void.class,ElectronicsMenu.class,Inventory.class,Component.class);
            var constructor=lookup.findConstructor(ElectronicsScreen.class,signature);
            var site=LambdaMetafactory.metafactory(lookup,"create",MethodType.methodType(factory),
                    MethodType.methodType(Screen.class,AbstractContainerMenu.class,Inventory.class,Component.class),constructor,constructor.type());
            lookup.findStatic(MenuScreens.class,"register",MethodType.methodType(void.class,MenuType.class,factory))
                    .invoke(ElectronicsBlock.MENU,site.getTarget().invoke());
        } catch(Throwable e) { throw new IllegalStateException("Electronics furnace screen registration failed",e); }
    }

    @Override public void extractBackground(GuiGraphicsExtractor g,int mx,int my,float tick) {
        super.extractBackground(g,mx,my,tick);
        g.blit(RenderPipelines.GUI_TEXTURED,TEXTURE,leftPos,topPos,0,0,176,166,256,256);
    }
}
