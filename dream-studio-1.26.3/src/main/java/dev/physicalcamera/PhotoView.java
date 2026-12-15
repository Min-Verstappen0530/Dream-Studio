package dev.physicalcamera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

final class PhotoView extends Screen {
    private final PrinterPicture picture=new PrinterPicture("printed_photo_view");
    private final byte[] jpeg;
    PhotoView(byte[] jpeg) { super(Component.translatable("item.physical_camera.printed_photo")); this.jpeg=jpeg; }
    static boolean open(ItemStack stack) {
        if (!stack.is(PrinterBlock.photo)) return false;
        var minecraft=Minecraft.getInstance();
        minecraft.gui.setScreen(new PhotoView(PrinterPhoto.pixels(stack)));
        return true;
    }
    @Override protected void init() { picture.load(jpeg); }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float tick) {
        super.extractRenderState(g,mx,my,tick);
        int w=width-32,h=height-32;
        g.fill(12,12,width-12,height-12,0xffeee8d9);
        if (picture.ready()) picture.draw(g,16,16,w,h);
        else g.centeredText(font,Component.translatable("screen.physical_camera.printer.error"),width/2,height/2,0xff443a35);
    }
    @Override public void removed() { picture.clear(); super.removed(); }
}
