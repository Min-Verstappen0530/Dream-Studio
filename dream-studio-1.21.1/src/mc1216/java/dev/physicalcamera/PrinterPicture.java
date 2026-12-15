package dev.physicalcamera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.resources.ResourceLocation;

final class PrinterPicture {
    private final ResourceLocation texture;
    private int width,height;
    PrinterPicture(String name) { texture=CameraEquipment.id(name); }
    net.minecraft.resources.ResourceLocation texture() { return texture; }
    float aspect() { return width/(float)height; }
    boolean ready() { return width>0; }
    boolean load(byte[] bytes) {
        clear();
        try {
            var source=AlbumPhoto.decode(bytes);
            int w=source.getWidth(), h=source.getHeight();
            var image=new NativeImage(w,h,false);
            for(int y=0;y<h;y++) for(int x=0;x<w;x++) {
                int argb=source.getRGB(x,y);
                image.setPixel(x,y,argb);
            }
            var dynamic=new DynamicTexture(() -> "Dream Studio printer preview", image);
            Minecraft.getInstance().getTextureManager().register(texture,dynamic);
            width=w; height=h; return true;
        } catch(java.io.IOException e) { return false; }
    }
    void draw(GuiGraphics g,int x,int y,int w,int h) {
        if (!ready()) return;
        int dw=Math.min(w,h*width/height), dh=dw*height/width;
        int left=x+(w-dw)/2, top=y+(h-dh)/2;
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, texture, left, top, 0f, 0f, dw, dh, width, height, width, height);
    }
    void clear() {
        if (ready()) Minecraft.getInstance().getTextureManager().release(texture);
        width=0; height=0;
    }
}
