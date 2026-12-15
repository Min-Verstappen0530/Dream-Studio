#if !defined(__x86_64__) || defined(__AVX__) || defined(__AVX2__) || defined(__AVX512F__)
#error "Build the Windows OptiX bridge for baseline x86-64 using build_ptx.py"
#endif

#include <cuda.h>
#include <optix.h>
#include <optix_function_table_definition.h>
#include <optix_stubs.h>
#include <optix_stack_size.h>
#include <algorithm>
#include <chrono>
#include <cmath>
#include <vector>
#include "reflection_types.h"

namespace {
constexpr size_t reserve = 768ull*1024*1024;
constexpr size_t maxAccel = 128ull*1024*1024;

struct Cuda {
    HMODULE library = GetModuleHandleW(L"nvcuda.dll");
    template<class T> T load(const char* symbol) const {
        return library ? reinterpret_cast<T>(GetProcAddress(library,symbol)) : nullptr;
    }
    decltype(&cuMemAlloc) alloc = load<decltype(&cuMemAlloc)>("cuMemAlloc_v2");
    decltype(&cuMemFree) free = load<decltype(&cuMemFree)>("cuMemFree_v2");
    decltype(&cuMemcpyHtoD) upload = load<decltype(&cuMemcpyHtoD)>("cuMemcpyHtoD_v2");
    decltype(&cuStreamSynchronize) wait = load<decltype(&cuStreamSynchronize)>("cuStreamSynchronize");
    decltype(&cuMemGetInfo) memory = load<decltype(&cuMemGetInfo)>("cuMemGetInfo_v2");

    bool ready() const { return alloc && free && upload && wait && memory; }
};

struct Buffer {
    const Cuda& cuda;
    CUdeviceptr ptr = 0;
    ~Buffer() { if (ptr) cuda.free(ptr); }

    bool allocate(size_t bytes) { return cuda.alloc(&ptr,bytes) == CUDA_SUCCESS; }
    template<class T> bool put(const T* data, size_t count) const {
        return cuda.upload(ptr,data,count*sizeof(T)) == CUDA_SUCCESS;
    }
    template<class T> bool copy(const T* data, size_t count) {
        return allocate(count*sizeof(T)) && put(data,count);
    }
};

struct Scene {
    OptixDeviceContext context = nullptr;
    OptixModule module = nullptr;
    OptixProgramGroup groups[3] = {};
    OptixPipeline pipeline = nullptr;

    ~Scene() {
        if (pipeline) optixPipelineDestroy(pipeline);
        for (auto group : groups) if (group) optixProgramGroupDestroy(group);
        if (module) optixModuleDestroy(module);
        if (context) optixDeviceContextDestroy(context);
    }
};

struct Vertex { float x,y,z; };
struct alignas(OPTIX_SBT_RECORD_ALIGNMENT) Record { char header[OPTIX_SBT_RECORD_HEADER_SIZE]; };

float depth(Pixel pixel) { return pixel.reflector > 0 ? pixel.reflector : pixel.depth; }

bool sameSurface(const Pixel& a,const Pixel& b) {
    if (a.roughness > 0 && b.roughness > 0) {
        if (a.gx*b.gx+a.gy*b.gy+a.gz*b.gz < .99f) return false;
    } else if (a.roughness <= 0 && b.roughness <= 0) {
        if ((a.reflector > 0) != (b.reflector > 0)) return false;
        if (a.reflector > 0 && a.nx*b.nx+a.ny*b.ny+a.nz*b.nz < .99f) return false;
    }
    float za = depth(a), zb = depth(b);
    return za > .05f && zb > .05f && std::abs(za-zb) < .08f+.045f*std::min(za,zb);
}

int trace(const Pixel* host, CUdeviceptr input, CUdeviceptr output, CUstream stream,
          const char* code, size_t bytes, int width, int height, float tanX, float tanY, int rays, int bounces) {
    static const OptixResult initialized = optixInit();
    if (initialized != OPTIX_SUCCESS) return -2;
    Cuda cuda;
    if (!cuda.ready()) return -2;
    // Declare the context before its GPU allocations so it outlives them.
    Scene scene;
    OptixDeviceContextOptions contextOptions = {};
    if (optixDeviceContextCreate(nullptr,&contextOptions,&scene.context) != OPTIX_SUCCESS) return -2;
    unsigned int rt = 0;
    if (optixDeviceContextGetProperty(scene.context,OPTIX_DEVICE_PROPERTY_RTCORE_VERSION,&rt,sizeof(rt))
            != OPTIX_SUCCESS || rt == 0) return -2;

    int count = width*height;
    std::vector<Vertex> vertices(count);
    std::vector<Triangle> triangles;
    triangles.reserve(2*count);
    auto addTriangle = [&](unsigned int a,unsigned int b,unsigned int c) {
        if (sameSurface(host[a],host[b]) && sameSurface(host[b],host[c]) && sameSurface(host[c],host[a]))
            triangles.push_back({a,b,c});
    };
    for (int y=0;y<height;y++) {
        for (int x=0;x<width;x++) {
            unsigned int i = y*width+x;
            float z = depth(host[i]);
            vertices[i] = {(2*(x+.5f)/width-1)*tanX*z,(1-2*(y+.5f)/height)*tanY*z,z};
            if (x+1 < width && y+1 < height) {
                addTriangle(i,i+1,i+width);
                addTriangle(i+1,i+width+1,i+width);
            }
        }
    }
    if (triangles.empty()) return 0;
    Buffer verts{cuda}, indices{cuda}, scratch{cuda}, accel{cuda}, records{cuda}, parameters{cuda};
    if (!verts.copy(vertices.data(),vertices.size()) || !indices.copy(triangles.data(),triangles.size())) return 0;

    unsigned int flags = OPTIX_GEOMETRY_FLAG_DISABLE_ANYHIT;
    OptixBuildInput geometry = {};
    geometry.type = OPTIX_BUILD_INPUT_TYPE_TRIANGLES;
    auto& mesh = geometry.triangleArray;
    mesh.vertexBuffers = &verts.ptr;
    mesh.numVertices = (unsigned int)vertices.size();
    mesh.vertexFormat = OPTIX_VERTEX_FORMAT_FLOAT3;
    mesh.vertexStrideInBytes = sizeof(Vertex);
    mesh.indexBuffer = indices.ptr;
    mesh.numIndexTriplets = (unsigned int)triangles.size();
    mesh.indexFormat = OPTIX_INDICES_FORMAT_UNSIGNED_INT3;
    mesh.indexStrideInBytes = sizeof(Triangle);
    mesh.flags = &flags;
    mesh.numSbtRecords = 1;
    OptixAccelBuildOptions build = {};
    build.buildFlags = OPTIX_BUILD_FLAG_PREFER_FAST_BUILD;
    build.operation = OPTIX_BUILD_OPERATION_BUILD;
    OptixAccelBufferSizes sizes = {};
    if (optixAccelComputeMemoryUsage(scene.context,&build,&geometry,1,&sizes) != OPTIX_SUCCESS) return 0;
    size_t free = 0, total = 0, need = sizes.tempSizeInBytes+sizes.outputSizeInBytes;
    if (need > maxAccel || cuda.memory(&free,&total) != CUDA_SUCCESS || free < reserve+need) return 0;
    if (!scratch.allocate(sizes.tempSizeInBytes) || !accel.allocate(sizes.outputSizeInBytes)) return 0;

    OptixPipelineCompileOptions options = {};
    options.traversableGraphFlags = OPTIX_TRAVERSABLE_GRAPH_FLAG_ALLOW_SINGLE_GAS;
    options.numPayloadValues = 1;
    options.numAttributeValues = 2;
    options.pipelineLaunchParamsVariableName = "photo";
    options.usesPrimitiveTypeFlags = OPTIX_PRIMITIVE_TYPE_FLAGS_TRIANGLE;
    OptixModuleCompileOptions moduleOptions = {};
    moduleOptions.optLevel = OPTIX_COMPILE_OPTIMIZATION_DEFAULT;
    if (optixModuleCreate(scene.context,&moduleOptions,&options,code,bytes,nullptr,nullptr,&scene.module)
            != OPTIX_SUCCESS) return 0;
    OptixProgramGroupDesc desc[3] = {};
    desc[0].kind = OPTIX_PROGRAM_GROUP_KIND_RAYGEN;
    desc[0].raygen = {scene.module,"__raygen__photo"};
    desc[1].kind = OPTIX_PROGRAM_GROUP_KIND_MISS;
    desc[1].miss = {scene.module,"__miss__photo"};
    desc[2].kind = OPTIX_PROGRAM_GROUP_KIND_HITGROUP;
    desc[2].hitgroup.moduleCH = scene.module;
    desc[2].hitgroup.entryFunctionNameCH = "__closesthit__sample";
    OptixProgramGroupOptions groupOptions = {};
    if (optixProgramGroupCreate(scene.context,desc,3,&groupOptions,nullptr,nullptr,scene.groups)
            != OPTIX_SUCCESS) return 0;
    OptixPipelineLinkOptions link = {};
    link.maxTraceDepth = 1;
    if (optixPipelineCreate(scene.context,&options,&link,scene.groups,3,nullptr,nullptr,&scene.pipeline)
            != OPTIX_SUCCESS) return 0;
    OptixStackSizes stacks = {};
    for (auto group : scene.groups)
        if (optixUtilAccumulateStackSizes(group,&stacks,scene.pipeline) != OPTIX_SUCCESS) return 0;
    unsigned int traversal = 0, state = 0, continuation = 0;
    if (optixUtilComputeStackSizes(&stacks,1,0,0,&traversal,&state,&continuation) != OPTIX_SUCCESS
            || optixPipelineSetStackSize(scene.pipeline,traversal,state,continuation,1) != OPTIX_SUCCESS) return 0;
    Record table[3] = {};
    for (int i=0;i<3;i++) if (optixSbtRecordPackHeader(scene.groups[i],&table[i]) != OPTIX_SUCCESS) return 0;
    if (!records.copy(table,3) || !parameters.allocate(sizeof(RtParameters))) return 0;
    OptixShaderBindingTable sbt = {};
    sbt.raygenRecord = records.ptr;
    sbt.missRecordBase = records.ptr+sizeof(Record);
    sbt.missRecordStrideInBytes = sizeof(Record);
    sbt.missRecordCount = 1;
    sbt.hitgroupRecordBase = records.ptr+2*sizeof(Record);
    sbt.hitgroupRecordStrideInBytes = sizeof(Record);
    sbt.hitgroupRecordCount = 1;

    OptixTraversableHandle gas = 0;
    auto built = optixAccelBuild(scene.context,stream,&build,&geometry,1,scratch.ptr,sizes.tempSizeInBytes,
                                 accel.ptr,sizes.outputSizeInBytes,&gas,nullptr,0);
    if (cuda.wait(stream) != CUDA_SUCCESS || built != OPTIX_SUCCESS) return 0;
    RtParameters launch{reinterpret_cast<const Pixel*>(input),reinterpret_cast<Reflection*>(output),
                        reinterpret_cast<const Triangle*>(indices.ptr),gas,width,height,rays,bounces,0,0,tanX,tanY};
    auto started = std::chrono::steady_clock::now();
    int batch = std::clamp(4096*32*3/(rays*bounces),128,4096);
    for (int first=0;first<count;first+=batch) {
        if (std::chrono::steady_clock::now()-started > std::chrono::milliseconds(450)) return -1;
        launch.start = first;
        launch.end = std::min(count,first+batch);
        if (!parameters.put(&launch,1)) return 0;
        auto submitted = optixLaunch(scene.pipeline,stream,parameters.ptr,sizeof(launch),&sbt,launch.end-first,1,1);
        if (cuda.wait(stream) != CUDA_SUCCESS || submitted != OPTIX_SUCCESS) return 0;
    }
    return 1;
}
}

extern "C" __declspec(dllexport) int dreamStudioOptix(const Pixel* host, CUdeviceptr input, CUdeviceptr output,
        CUstream stream, const char* code, size_t bytes, int width, int height, float tanX, float tanY, int rays, int bounces) {
    if (!host || !input || !output || !code || width < 2 || height < 2 || (long long)width*height > 256000
            || !(tanX > 0 && tanY > 0) || rays < 1 || rays > 64 || bounces < 1 || bounces > 5) return 0;
    try {
        return trace(host,input,output,stream,code,bytes,width,height,tanX,tanY,rays,bounces);
    } catch (const std::exception&) {
        return 0;
    }
}
