package dev.physicalcamera;

import java.util.Arrays;

/** The isolated flat surface contributes no correction; visible receivers and blockers do. */
public final class ReflectionCheck {
    private static final int WIDTH = 192, HEIGHT = 128;
    private static final int IN = CudaPhotoBackend.PIXEL_FLOATS, OUT = CudaPhotoBackend.OUTPUT_FLOATS;

    public static void main(String[] args) throws InterruptedException {
        String backend = args.length == 0 ? "CPU" : args[0];
        if (!backend.equals("CPU")) {
            long deadline = System.nanoTime()+5_000_000_000L;
            while (CudaPhotoBackend.availability() == CudaPhotoBackend.Availability.CHECKING && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            require(CudaPhotoBackend.availability() == CudaPhotoBackend.Availability.READY,"CUDA availability");
        }
        float[] shade = run(backend,scene(false),2,32);
        float[] emission = run(backend,scene(true),2,32);
        require(shade.length == WIDTH*HEIGHT*OUT && shade[3] == 0,"unsupported pixel excluded");
        float[] flat = new float[WIDTH*HEIGHT*IN];
        for (int i = 0; i < flat.length; i += IN) {
            surface(flat,i,8,0,-1,.5f,.04f);
            flat[i+5] = flat[i+6] = flat[i+7] = .4f;
            flat[i+15] = .2f;
            flat[i+16] = .8f;
        }
        var isolated = run(backend,flat,2,32);
        int center = ((HEIGHT/2)*WIDTH+WIDTH/2)*OUT;
        require(isolated[center] == 0 && isolated[center+4] == 0 && isolated[center+7] == 0,
                "the shader's direct light and sky are not reapplied on a surface with no hits");
        for (int y = 0; y < HEIGHT; y++) for (int x = 0; x < WIDTH/2; x++) {
            int i = (y*WIDTH+x)*IN;
            flat[i] = flat[i+1] = 7.1f;
        }
        var contact = run(backend,flat,2,32);
        float strongestContact = 0;
        for (int i = 7; i < contact.length; i += OUT) strongestContact = Math.max(strongestContact,contact[i]);
        require(strongestContact > .025f && strongestContact <= 1,"nearby geometry produces bounded contact occlusion");
        float red = 0, green = 0;
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int p = ((HEIGHT/2+dy)*WIDTH+WIDTH/2+dx)*OUT;
                red += emission[p+4]-shade[p+4];
                green += emission[p+5]-shade[p+5];
            }
        }
        require(red > .05f && red > green*3,"reflective receiver sees the coloured source");
        require(!Arrays.equals(emission,run(backend,scene(true),1,8)),"path settings control the calculation");
        for (float v : emission) require(Float.isFinite(v) && v >= 0,"finite nonnegative transport");
        System.out.printf("ASSIST_CHECK %s unchanged without hits, contact %.3f, reflected emitter energy R=%.3f G=%.3f%n",
                backend,strongestContact,red,green);
    }

    private static float[] scene(boolean emission) {
        var pixels = new float[WIDTH*HEIGHT*IN];
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 1; x < WIDTH; x++) {
                int i = (y*WIDTH+x)*IN;
                surface(pixels,i,11,0,-1,.7f,.04f);
                pixels[i+5] = pixels[i+6] = pixels[i+7] = .55f;
                pixels[i+15] = .12f;
                pixels[i+16] = .02f;
                if (Math.abs(y-HEIGHT/2) < 14 && x >= 134 && x <= 153) {
                    surface(pixels,i,8,-.900f,.436f,.7f,.04f);
                    pixels[i+5] = .9f;
                    pixels[i+6] = pixels[i+7] = .01f;
                    pixels[i+18] = emission ? 1.3f : 0;
                }
                if (Math.abs(y-HEIGHT/2) < 3 && Math.abs(x-WIDTH/2) < 3) {
                    surface(pixels,i,6,.85f,-.527f,.015f,.78f);
                }
            }
        }
        return pixels;
    }

    private static void surface(float[] p, int i, float depth, float nx, float nz, float roughness, float f0) {
        p[i] = p[i+1] = depth;
        p[i+2] = p[i+12] = nx;
        p[i+4] = p[i+14] = nz;
        p[i+8] = roughness;
        p[i+9] = p[i+10] = p[i+11] = f0;
    }

    private static float[] run(String backend, float[] pixels, int bounces, int rays) {
        // Turning CUDA compute off still permits available RT hardware traversal.
        var settings = new PhotoPathSettings(true,bounces,rays,75,backend.equals("CUDA"));
        if (backend.equals("CPU")) return CpuPhotoPaths.trace(pixels,WIDTH,HEIGHT,1,.7f,settings);
        var result = CudaPhotoBackend.trace(pixels,WIDTH,HEIGHT,1,.7f,settings);
        require(result != null && CudaPhotoBackend.lastTracer().name().equals(backend),"selected backend "+backend);
        return result;
    }

    private static void require(boolean valid, String description) {
        if (!valid) throw new AssertionError(description);
    }
}
