package dev.physicalcamera;

import java.util.stream.IntStream;

/** Portable implementation of tools/cuda/reflection_model.cuh and its depth-buffer traversal. */
final class CpuPhotoPaths {
    private static final int INPUT = CudaPhotoBackend.PIXEL_FLOATS, OUTPUT = CudaPhotoBackend.OUTPUT_FLOATS;
    private static final Vec ZERO = new Vec(0,0,0), ONE = new Vec(1,1,1);
    private static final Vec Z = new Vec(0,0,1), Y = new Vec(0,1,0);

    private record Vec(float x, float y, float z) {
        Vec add(Vec v) { return new Vec(x+v.x,y+v.y,z+v.z); }
        Vec subtract(Vec v) { return new Vec(x-v.x,y-v.y,z-v.z); }
        Vec scale(float s) { return new Vec(x*s,y*s,z*s); }
        Vec times(Vec v) { return new Vec(x*v.x,y*v.y,z*v.z); }
        float dot(Vec v) { return x*v.x+y*v.y+z*v.z; }
        Vec cross(Vec v) { return new Vec(y*v.z-z*v.y,z*v.x-x*v.z,x*v.y-y*v.x); }
        Vec unit() { return scale((float)(1/Math.sqrt(Math.max(dot(this),1e-10)))); }
        float max() { return Math.max(x,Math.max(y,z)); }
    }

    private static final class Random {
        int state;
        float obscured;
        Random(int pixel) { state = (pixel+1)*747796405 | 1; }
        float next() {
            state ^= state<<13;
            state ^= state>>>17;
            state ^= state<<5;
            return (state>>>8)*0x1.0p-24f;
        }
    }

    private final int width, height;
    private final float tanX, tanY;
    private final float[] input, output;

    private CpuPhotoPaths(float[] input, int width, int height, float tanX, float tanY) {
        this.input = input;
        this.width = width;
        this.height = height;
        this.tanX = tanX;
        this.tanY = tanY;
        output = new float[width*height*OUTPUT];
    }

    static float[] trace(float[] input, int width, int height, float tanX, float tanY, PhotoPathSettings settings) {
        var paths = new CpuPhotoPaths(input,width,height,tanX,tanY);
        IntStream.range(0,height).parallel().forEach(y -> {
            for (int x = 0; x < width; x++) paths.shade(y*width+x,settings.rays(),settings.bounces());
        });
        return paths.output;
    }

    private void shade(int pixel, int rays, int bounces) {
        int i = pixel*INPUT;
        if (input[i+1] <= 0) return;
        var random = new Random(pixel);
        int specularRays = Math.max(1,rays/4), diffuseRays = Math.max(1,rays-specularRays);
        Vec diffuse = ZERO, specular = ZERO;
        for (int n = 0; n < diffuseRays; n++) diffuse = diffuse.add(path(pixel,bounces,false,random));
        for (int n = 0; n < specularRays; n++) specular = specular.add(path(pixel,bounces,true,random));
        diffuse = diffuse.scale(1f/diffuseRays);
        specular = specular.scale(1f/specularRays);
        int o = pixel*OUTPUT;
        output[o] = diffuse.x; output[o+1] = diffuse.y; output[o+2] = diffuse.z; output[o+3] = 1;
        output[o+4] = specular.x; output[o+5] = specular.y; output[o+6] = specular.z;
        output[o+7] = random.obscured/diffuseRays;
    }

    private Vec path(int pixel, int bounces, boolean specular, Random random) {
        int i = pixel*INPUT;
        Vec launch = point(pixel,input[i+1]), direction = launch.unit();
        Vec throughput = ONE, energy = ZERO;
        for (int bounce = 0; bounce < bounces; bounce++) {
            Vec geometry = vector(i+12), normal = vector(i+2);
            if (direction.dot(normal) > -.01f) normal = geometry;
            Vec f0 = vector(i+9), f = fresnel(f0,-direction.dot(normal));
            if (bounce != 0) {
                energy = energy.add(source(i).times(vector(i+5)).times(throughput));
                float chance = Math.clamp(f.max(),.12f,.9f);
                specular = random.next() < chance;
                throughput = throughput.scale(1/(specular ? chance : 1-chance));
            }
            if (specular) {
                float roughness = input[i+8];
                Vec half = visibleNormal(direction.scale(-1),normal,roughness,random);
                f = fresnel(f0,-direction.dot(half));
                direction = direction.subtract(half.scale(2*direction.dot(half)));
                float cosine = direction.dot(normal), alpha2 = roughness*roughness;
                if (cosine <= 0) break;
                float smith = 2*cosine/(cosine+(float)Math.sqrt(alpha2+(1-alpha2)*cosine*cosine));
                throughput = throughput.times(f).scale(smith);
            } else {
                direction = hemisphere(normal,random);
                throughput = throughput.times(ONE.subtract(f));
                if (bounce != 0) throughput = throughput.times(vector(i+5));
            }
            if (direction.dot(geometry) <= .001f || throughput.max() < .002f) break;
            int hit = intersect(launch.add(geometry.scale(.026f)),direction,pixel);
            if (hit < 0) break;
            if (bounce == 0 && !specular) {
                Vec separation = point(hit,depth(hit)).subtract(launch);
                float distance = (float)Math.sqrt(separation.dot(separation));
                random.obscured += Math.max(0,1-distance/2.5f);
                throughput = throughput.scale(Math.max(0,1-distance/8));
            }
            i = hit*INPUT;
            if (input[i+1] <= 0) break;
            if (bounce+1 == bounces) return energy.add(throughput.times(source(i)).times(vector(i+5)));
            launch = point(hit,input[i+1]);
            pixel = hit;
        }
        return energy;
    }

    private static Vec fresnel(Vec f0, float cosine) {
        float grazing = 1-Math.clamp(cosine,0,1), g2 = grazing*grazing;
        return f0.add(ONE.subtract(f0).scale(g2*g2*grazing));
    }

    private static Vec visibleNormal(Vec view, Vec normal, float alpha, Random random) {
        Vec tangent = (Math.abs(normal.z) < .999f ? Z : Y).cross(normal).unit();
        Vec bitangent = normal.cross(tangent);
        Vec stretched = new Vec(alpha*view.dot(tangent),alpha*view.dot(bitangent),view.dot(normal)).unit();
        float radial = stretched.x*stretched.x+stretched.y*stretched.y;
        Vec t = radial > 1e-8f ? new Vec(-stretched.y,stretched.x,0).scale((float)(1/Math.sqrt(radial))) : new Vec(1,0,0);
        Vec b = stretched.cross(t);
        float radius = (float)Math.sqrt(random.next());
        double angle = Math.TAU*random.next();
        float x = radius*(float)Math.cos(angle), y = radius*(float)Math.sin(angle);
        float blend = .5f*(1+stretched.z);
        y = (1-blend)*(float)Math.sqrt(Math.max(0,1-x*x))+blend*y;
        Vec h = t.scale(x).add(b.scale(y)).add(stretched.scale((float)Math.sqrt(Math.max(0,1-x*x-y*y))));
        return tangent.scale(alpha*h.x).add(bitangent.scale(alpha*h.y)).add(normal.scale(Math.max(0,h.z))).unit();
    }

    private static Vec hemisphere(Vec n, Random random) {
        Vec tangent = (Math.abs(n.z) < .999f ? Z : Y).cross(n).unit();
        Vec bitangent = n.cross(tangent);
        float r2 = random.next(), r = (float)Math.sqrt(r2);
        double angle = Math.TAU*random.next();
        return tangent.scale(r*(float)Math.cos(angle)).add(bitangent.scale(r*(float)Math.sin(angle)))
                .add(n.scale((float)Math.sqrt(1-r2)));
    }

    private Vec source(int i) {
        float sky = input[i+15], sun = input[i+16], local = input[i+17], emission = input[i+18];
        return new Vec((sun+local+.8f*sky)*(1-input[i+9])+emission,
                (.93f*sun+.74f*local+.91f*sky)*(1-input[i+10])+emission,
                (.82f*sun+.50f*local+sky)*(1-input[i+11])+emission);
    }

    private Vec vector(int i) { return new Vec(input[i],input[i+1],input[i+2]); }

    private Vec point(int p, float z) {
        return new Vec((2*(p%width+.5f)/width-1)*tanX*z,(1-2*(p/width+.5f)/height)*tanY*z,z);
    }

    private int screen(float x, float y, float z) {
        if (z <= .05f) return -1;
        float u = .5f+.5f*x/(tanX*z), v = .5f-.5f*y/(tanY*z);
        return u >= 0 && u < 1 && v >= 0 && v < 1 ? Math.min(width-1,(int)(u*width))
                +width*Math.min(height-1,(int)(v*height)) : -1;
    }

    private float depth(int p) {
        if (p < 0) return 0;
        int i = p*INPUT;
        return input[i+1] > 0 ? input[i+1] : input[i];
    }

    private int intersect(Vec start, Vec direction, int previous) {
        float t = .045f+.003f*start.z, last = 0;
        boolean inFront = false;
        for (int step = 0; step < 40 && t < 48; step++) {
            float z = start.z+direction.z*t;
            int p = screen(start.x+direction.x*t,start.y+direction.y*t,z);
            if (p < 0) break;
            float visible = depth(p);
            if (p != previous && visible > 0) {
                if (z < visible) inFront = true;
                else if (inFront) {
                    float low = last, high = t;
                    for (int s = 0; s < 5; s++) {
                        float mid = (low+high)*.5f, mz = start.z+direction.z*mid;
                        int q = screen(start.x+direction.x*mid,start.y+direction.y*mid,mz);
                        float d = depth(q);
                        if (q == previous || d <= 0 || mz < d) low = mid;
                        else high = mid;
                    }
                    float hz = start.z+direction.z*high;
                    int q = screen(start.x+direction.x*high,start.y+direction.y*high,hz);
                    float delta = hz-depth(q);
                    return q >= 0 && q != previous && delta >= 0 && delta <= .045f+.025f*hz ? q : -1;
                }
            }
            last = t;
            t += .055f+.012f*start.z+.16f*t;
        }
        return -1;
    }
}
