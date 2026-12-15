package dev.physicalcamera;

import java.awt.Image;
import java.awt.Rectangle;
import java.awt.Transparency;
import java.awt.color.ColorSpace;
import java.awt.image.ColorModel;
import java.awt.image.ComponentColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.Raster;
import java.awt.image.RenderedImage;
import java.awt.image.SampleModel;
import java.awt.image.WritableRaster;
import java.util.Vector;

/** ImageIO reads successive scanlines. Develop only one full-width strip at a time. */
final class MosaicImage implements RenderedImage {
    private static final int ROWS = 64;
    private static final ColorModel RGB = new ComponentColorModel(ColorSpace.getInstance(ColorSpace.CS_sRGB),
            false,false,Transparency.OPAQUE,DataBuffer.TYPE_USHORT);
    private final short[] mosaic, srgb;
    private final int width, height;
    private final SampleModel sampleModel;
    private Raster strip;

    MosaicImage(short[] mosaic, int width, int height, int white) {
        this.mosaic = mosaic;
        this.width = width;
        this.height = height;
        srgb = RecordingMedia.srgbTable(white);
        sampleModel = RGB.createCompatibleSampleModel(width,getTileHeight());
    }

    @Override public synchronized Raster getTile(int x, int y) {
        if (x != 0 || y < 0 || y >= getNumYTiles()) throw new IndexOutOfBoundsException();
        int first = y*getTileHeight();
        if (strip == null || strip.getMinY() != first) {
            // Interpolation reads the full mosaic, including neighbors across strip boundaries.
            strip = RecordingMedia.demosaicRows(mosaic,width,height,first,Math.min(ROWS,height-first),true,srgb);
        }
        return strip;
    }

    @Override public Raster getData(Rectangle region) {
        if (!new Rectangle(width,height).contains(region)) throw new IllegalArgumentException("Outside image");
        int tile = region.y/getTileHeight();
        if (tile == (region.y+region.height-1)/getTileHeight()) {
            return getTile(0,tile).createChild(region.x,region.y,region.width,region.height,region.x,region.y,null);
        }
        return copyData(Raster.createWritableRaster(sampleModel.createCompatibleSampleModel(region.width,region.height),
                region.getLocation()));
    }

    @Override public Raster getData() { return copyData(null); }

    @Override public WritableRaster copyData(WritableRaster target) {
        if (target == null) target = RGB.createCompatibleWritableRaster(width,height);
        for (int y = 0; y < getNumYTiles(); y++) {
            if (target.getBounds().intersects(0,y*getTileHeight(),width,getTileHeight())) target.setRect(getTile(0,y));
        }
        return target;
    }

    @Override public ColorModel getColorModel() { return RGB; }
    @Override public SampleModel getSampleModel() { return sampleModel; }
    @Override public int getWidth() { return width; }
    @Override public int getHeight() { return height; }
    @Override public int getTileWidth() { return width; }
    @Override public int getTileHeight() { return Math.min(ROWS,height); }
    @Override public int getNumXTiles() { return 1; }
    @Override public int getNumYTiles() { return (height+ROWS-1)/ROWS; }
    @Override public int getMinX() { return 0; }
    @Override public int getMinY() { return 0; }
    @Override public int getMinTileX() { return 0; }
    @Override public int getMinTileY() { return 0; }
    @Override public int getTileGridXOffset() { return 0; }
    @Override public int getTileGridYOffset() { return 0; }
    @Override public Object getProperty(String name) { return Image.UndefinedProperty; }
    @Override public String[] getPropertyNames() { return null; }
    @Override public Vector<RenderedImage> getSources() { return null; }
}
