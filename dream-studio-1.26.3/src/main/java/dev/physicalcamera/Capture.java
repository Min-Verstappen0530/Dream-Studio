package dev.physicalcamera;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;

final class Capture {
    @FunctionalInterface
    interface Scene {
        // Photon radiance integrated over a band, in photons / (s mm² sr).
        double radiance(Optics.Ray ray, int band);
    }

    @FunctionalInterface
    interface Sampler {
        void sample(int x, int y, Random random, double[] exposure, int offset);
    }

    private final Sampler sampler;
    private final int width, height;
    private final double seconds, sampleArea;
    private final double[] exposure;
    private final Random random;
    private final long seed;
    private int pixel;

    Capture(Optics.Camera camera, Scene scene, int width, int height, int samples,
            double seconds, long seed) {
        this(worldSampler(camera,scene,width,height,samples),width,height,seconds,seed,
                Optics.SENSOR_WIDTH*Optics.SENSOR_HEIGHT/(width*height));
    }

    private Capture(Sampler sampler, int width, int height, double seconds, long seed, double sampleArea) {
        this.sampler = sampler;
        this.width = width;
        this.height = height;
        this.seconds = seconds;
        this.seed = seed;
        this.sampleArea = sampleArea;
        exposure = new double[width*height*3];
        random = new Random(seed);
    }

    boolean advance(int pixelBudget) {
        int end = Math.min(width*height,pixel+pixelBudget);
        for (; pixel < end; pixel++) {
            expose(pixel,random);
        }
        return pixel == width*height;
    }

    private void expose(int index, Random rng) {
        sampler.sample(index%width,index/width,rng,exposure,3*index);
        for (int band = 0; band < 3; band++) {
            exposure[3*index+band] *= seconds*sampleArea;
        }
    }

    private static Sampler worldSampler(Optics.Camera camera, Scene scene, int width, int height, int samples) {
        return (col,row,rng,photons,offset) -> {
            for (int sample = 0; sample < samples; sample++) {
                // The lens inverts the sensor image. Orient coordinates for the PNG.
                double x = (.5-(col+rng.nextDouble())/width)*Optics.SENSOR_WIDTH;
                double y = ((row+rng.nextDouble())/height-.5)*Optics.SENSOR_HEIGHT;
                double radius = camera.stopRadius()*Math.sqrt(rng.nextDouble());
                double theta = rng.nextDouble()*Math.TAU;
                double px = radius*Math.cos(theta), py = radius*Math.sin(theta);
                for (int band = 0; band < 3; band++) {
                    Optics.Trace trace = camera.trace(x,y,px,py,band,rng);
                    if (trace != null) {
                        photons[offset+band] += trace.throughput()*scene.radiance(trace.ray(),band);
                    }
                }
            }
            for (int band = 0; band < 3; band++) {
                photons[offset+band] /= samples;
            }
        };
    }

    void writeCmos(Path directory, int cmosIso) throws IOException {
        Files.createDirectories(directory);
        writeCmosFiles(directory.resolve("cmos.png"),directory.resolve("capture.dng"),cmosIso);
    }

    void writeCmosFiles(Path png, Path dng, int cmosIso) throws IOException {
        writeCmosFiles(png,dng,cmosIso,null);
    }

    void writeCmosFiles(Path png, Path dng, int cmosIso, PhotoExif exif) throws IOException {
        if (pixel != width*height) {
            throw new IllegalStateException("Exposure is still in progress.");
        }
        var mosaic = RecordingMedia.cmosMosaic(exposure,width,height,seconds,cmosIso,new Random(seed ^ 19));
        writeImage(RecordingMedia.demosaic(mosaic,width,height,false),png,exif);
        RawDng.write(dng,width,height,mosaic,SensorFormat.Z8_FX,exif);
    }

    static void writeImage(BufferedImage image, Path path) throws IOException {
        writeImage(image,path,null);
    }

    static void writeImage(BufferedImage image, Path path, PhotoExif exif) throws IOException {
        var buffer = new ByteArrayOutputStream();
        if (!ImageIO.write(image,"png",buffer)) {
            throw new IOException("No PNG writer available.");
        }
        Files.write(path,exif == null ? buffer.toByteArray() : withMetadata(buffer.toByteArray(),exif));
    }

    /**
     * Inserts the EXIF and XMP chunks directly after IHDR, where PNG readers expect them and
     * ahead of the image data. Adobe takes the lens identity from the XMP packet.
     */
    private static byte[] withMetadata(byte[] png, PhotoExif exif) {
        if (png.length < 8) return png;
        int length = ((png[8]&0xff)<<24)|((png[9]&0xff)<<16)|((png[10]&0xff)<<8)|(png[11]&0xff);
        int split = 8+12+length;
        if (split >= png.length) return png;
        var extras = new ByteArrayOutputStream();
        writeChunk(extras,"eXIf",exif.standalone());
        writeChunk(extras,"iTXt",xmpText(exif.xmp()));
        byte[] inserted = extras.toByteArray();
        byte[] out = new byte[png.length+inserted.length];
        System.arraycopy(png,0,out,0,split);
        System.arraycopy(inserted,0,out,split,inserted.length);
        System.arraycopy(png,split,out,split+inserted.length,png.length-split);
        return out;
    }

    /** International text chunk carrying an uncompressed XMP packet. */
    private static byte[] xmpText(String xmp) {
        byte[] keyword = "XML:com.adobe.xmp".getBytes(StandardCharsets.US_ASCII);
        byte[] text = xmp.getBytes(StandardCharsets.UTF_8);
        var data = java.nio.ByteBuffer.allocate(keyword.length+5+text.length);
        // keyword, NUL, compression flag, compression method, empty language, empty translated keyword
        data.put(keyword).put((byte)0).put((byte)0).put((byte)0).put((byte)0).put((byte)0).put(text);
        return data.array();
    }

    private static void writeChunk(ByteArrayOutputStream out, String type, byte[] data) {
        byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        var crc = new CRC32();
        crc.update(name);
        crc.update(data);
        int crcValue = (int)crc.getValue();
        byte[] header = {(byte)(data.length>>>24),(byte)(data.length>>>16),(byte)(data.length>>>8),(byte)data.length};
        byte[] trailer = {(byte)(crcValue>>>24),(byte)(crcValue>>>16),(byte)(crcValue>>>8),(byte)crcValue};
        out.write(header,0,4);
        out.write(name,0,4);
        out.write(data,0,data.length);
        out.write(trailer,0,4);
    }
}
