#include <optix_device.h>
#include "reflection_model.cuh"

extern "C" {
__constant__ RtParameters photo;
}

struct RtTrace {
    __device__ int operator()(Vec start, Vec direction, int previous) const {
        unsigned int pixel = 0;
        optixTrace(photo.scene,make_float3(start.x,start.y,start.z),
                   make_float3(direction.x,direction.y,direction.z),.035f,48,0,255,
                   OPTIX_RAY_FLAG_DISABLE_ANYHIT,0,1,0,pixel);
        int hit = (int)pixel-1;
        return hit == previous ? -1 : hit;
    }
};

extern "C" __global__ void __raygen__photo() {
    int index = photo.start+optixGetLaunchIndex().x;
    if (index < photo.end) {
        photo.output[index] = shade(photo.pixels,index,photo.width,photo.height,photo.tanX,photo.tanY,
                                    photo.rays,photo.bounces,RtTrace{});
    }
}

extern "C" __global__ void __closesthit__sample() {
    auto vertices = photo.triangles[optixGetPrimitiveIndex()];
    auto bary = optixGetTriangleBarycentrics();
    float a = 1-bary.x-bary.y;
    unsigned int pixel = a >= bary.x && a >= bary.y ? vertices.a : bary.x >= bary.y ? vertices.b : vertices.c;
    optixSetPayload_0(pixel+1);
}

extern "C" __global__ void __miss__photo() { optixSetPayload_0(0); }
