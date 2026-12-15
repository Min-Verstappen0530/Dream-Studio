#include "reflection_model.cuh"

__device__ int screenIndex(Vec p, int width, int height, float tanX, float tanY) {
    if (p.z <= .05f) return -1;
    float u = .5f+.5f*p.x/(tanX*p.z), v = .5f-.5f*p.y/(tanY*p.z);
    if (!(u >= 0 && u < 1 && v >= 0 && v < 1)) return -1;
    return min(width-1,(int)(u*width))+width*min(height-1,(int)(v*height));
}

__device__ float visibleDepth(Pixel p) {
    return p.reflector > 0 ? p.reflector : p.depth;
}

// Find the first confident crossing of the depth buffer. Sky and offscreen
// misses contribute no colour. Near a discontinuity prefer missing over leaking.
__device__ int trace(const Pixel* pixels, int width, int height, float tanX, float tanY,
                     Vec start, Vec direction, int previous) {
    float t = .045f+.003f*start.z;
    float last = 0;
    bool inFront = false;
    for (int step = 0; step < 40 && t < 48; step++) {
        Vec p = start+direction*t;
        int index = screenIndex(p,width,height,tanX,tanY);
        if (index < 0) break;
        float z = visibleDepth(pixels[index]);
        if (index != previous && z > 0) {
            if (p.z < z) {
                inFront = true;
            } else if (inFront) {
                float lo = last, hi = t;
                for (int j = 0; j < 5; j++) {
                    float mid = (lo+hi)*.5f;
                    Vec q = start+direction*mid;
                    int cell = screenIndex(q,width,height,tanX,tanY);
                    float depth = cell < 0 ? 0 : visibleDepth(pixels[cell]);
                    if (cell == previous || depth <= 0 || q.z < depth) lo = mid;
                    else hi = mid;
                }
                Vec q = start+direction*hi;
                int cell = screenIndex(q,width,height,tanX,tanY);
                if (cell < 0 || cell == previous) return -1;
                float delta = q.z-visibleDepth(pixels[cell]);
                return delta >= 0 && delta <= .045f+.025f*q.z ? cell : -1;
            }
        }
        last = t;
        t += .055f+.012f*start.z+.16f*t;
    }
    return -1;
}

struct ScreenTrace {
    const Pixel* pixels;
    int width, height;
    float tanX, tanY;
    __device__ int operator()(Vec start, Vec direction, int previous) const {
        return trace(pixels,width,height,tanX,tanY,start,direction,previous);
    }
};

extern "C" __global__ void reflectPhoto(const Pixel* pixels, Reflection* output,
                                        int width, int height, float tanX, float tanY,
                                        int rays, int maxBounces, int start, int end) {
    int index = start+blockIdx.x*blockDim.x+threadIdx.x;
    if (index < end) output[index] = shade(pixels,index,width,height,tanX,tanY,rays,maxBounces,
                                           ScreenTrace{pixels,width,height,tanX,tanY});
}
