package dev.physicalcamera;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

final class AlbumPhoto {
    static final int MAX_HEIGHT = 1080;
    static final int MAX_BYTES = 900 * 1024;

    private AlbumPhoto() {}

    static BufferedImage fromMosaic(short[] mosaic, int width, int height, int white, int resolution) {
        int outputHeight = Math.min(height,resolution);
        int outputWidth = width*outputHeight/height;
        var image = new BufferedImage(outputWidth,outputHeight,BufferedImage.TYPE_INT_RGB);
        var pixels = ((DataBufferInt)image.getRaster().getDataBuffer()).getData();
        int cellWidth = width/2, cellHeight = height/2;
        // Average equal areas in the Bayer mosaic before applying the output transfer.
        for (int y = 0; y < outputHeight; y++) {
            int top = y*cellHeight/outputHeight;
            int bottom = Math.max(top+1,(y+1)*cellHeight/outputHeight);
            for (int x = 0; x < outputWidth; x++) {
                int left = x*cellWidth/outputWidth;
                int right = Math.max(left+1,(x+1)*cellWidth/outputWidth);
                int red = 0, green = 0, blue = 0;
                for (int row = top; row < bottom; row++) {
                    int offset = row*2*width;
                    for (int col = left; col < right; col++) {
                        int p = offset+col*2;
                        red += Short.toUnsignedInt(mosaic[p]);
                        green += Short.toUnsignedInt(mosaic[p+1])+Short.toUnsignedInt(mosaic[p+width]);
                        blue += Short.toUnsignedInt(mosaic[p+width+1]);
                    }
                }
                double area = (double)white*(right-left)*(bottom-top);
                pixels[y*outputWidth+x] = RecordingMedia.encodeSrgb(red/area)<<16
                        | RecordingMedia.encodeSrgb(green/(2*area))<<8 | RecordingMedia.encodeSrgb(blue/area);
            }
        }
        return image;
    }

    static byte[] encode(BufferedImage image) throws IOException {
        var writers = ImageIO.getImageWritersByFormatName("JPEG");
        if (!writers.hasNext()) throw new IOException("No JPEG writer available");
        var writer = writers.next();
        try {
            var parameters = writer.getDefaultWriteParam();
            parameters.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
            for (int quality = 82; quality >= 2; quality -= 10) {
                var data = new ByteArrayOutputStream();
                try (var stream = new MemoryCacheImageOutputStream(data)) {
                    parameters.setCompressionQuality(quality / 100f);
                    writer.setOutput(stream);
                    writer.write(null,new IIOImage(image,null,null),parameters);
                }
                if (data.size() <= MAX_BYTES) return data.toByteArray();
            }
            throw new IOException("JPEG exceeds the album photo size limit");
        } finally {
            writer.dispose();
        }
    }

    static BufferedImage decode(byte[] jpeg) throws IOException {
        if (jpeg.length < 4 || jpeg.length > MAX_BYTES || jpeg[0] != (byte)0xff || jpeg[1] != (byte)0xd8) {
            throw new IOException("Invalid album JPEG");
        }
        var readers = ImageIO.getImageReadersByFormatName("JPEG");
        if (!readers.hasNext()) throw new IOException("No JPEG reader available");
        var reader = readers.next();
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(jpeg))) {
            reader.setInput(stream,true,true);
            int width = reader.getWidth(0), height = reader.getHeight(0);
            if (height < 2 || height > MAX_HEIGHT || (width*2L != height*3L && width*3L != height*4L)) {
                throw new IOException("Invalid album photo dimensions");
            }
            return reader.read(0);
        } finally {
            reader.dispose();
        }
    }
}
