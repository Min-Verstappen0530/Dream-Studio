package dev.physicalcamera;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.*;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

final class PrinterPhoto {
    static final int LIMIT=48*1024;
    static final String IMAGE="photo_jpeg";
    static byte[] forPaper(byte[] original) throws IOException {
        var source=AlbumPhoto.decode(original);
        if (source.getWidth()<=480 && original.length<=LIMIT) return original;
        int width=Math.min(480,source.getWidth());
        var image=new BufferedImage(width,width*source.getHeight()/source.getWidth(),BufferedImage.TYPE_INT_RGB);
        var graphics=image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        graphics.drawImage(source,0,0,image.getWidth(),image.getHeight(),null);
        graphics.dispose();
        var writer=ImageIO.getImageWritersByFormatName("JPEG").next();
        try {
            var options=writer.getDefaultWriteParam();
            options.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            for (float quality : new float[]{.9f,.78f,.64f,.48f,.3f,.1f}) {
                var data=new ByteArrayOutputStream();
                try(var out=new MemoryCacheImageOutputStream(data)) {
                    options.setCompressionQuality(quality);
                    writer.setOutput(out);
                    writer.write(null,new IIOImage(image,null,null),options);
                }
                if (data.size()<=LIMIT) return data.toByteArray();
            }
            throw new IOException("Cannot encode printer image");
        } finally { writer.dispose(); }
    }
    static ItemStack item(byte[] jpeg) { return item(jpeg,""); }
    static String printId(ItemStack stack) {
        var data=stack.get(DataComponents.CUSTOM_DATA);
        return data==null ? "" : data.copyTag().getStringOr("print_id","");
    }
    static ItemStack item(byte[] jpeg,String printId) {
        var stack=new ItemStack(PrinterBlock.photo);
        var tag=new CompoundTag();
        tag.putByteArray(IMAGE,jpeg);
        if (!printId.isEmpty()) tag.putString("print_id",printId);
        stack.set(DataComponents.CUSTOM_DATA,CustomData.of(tag));
        return stack;
    }
    static byte[] pixels(ItemStack stack) {
        var data=stack.get(DataComponents.CUSTOM_DATA);
        return data==null ? new byte[0] : data.copyTag().getByteArray(IMAGE).orElse(new byte[0]);
    }
}
