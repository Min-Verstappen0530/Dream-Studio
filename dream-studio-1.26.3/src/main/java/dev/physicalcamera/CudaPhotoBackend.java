package dev.physicalcamera;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/** Optional Windows driver backend. The game keeps ownership of all render targets. */
final class CudaPhotoBackend {
    enum Availability { CHECKING, READY, UNAVAILABLE }
    private static final System.Logger LOG = System.getLogger("physical_camera.cuda");
    private static final int MAX_PIXELS = 256_000, BATCH = 4096, THREADS = 128;
    private static final long RESERVE = 768L*1024*1024, BUDGET_NS = 450_000_000L;
    private static final String KERNEL = "/assets/physical_camera/cuda/reflections.ptx";
    static final int PIXEL_FLOATS = 19, OUTPUT_FLOATS = 8; // tools/cuda/reflection_types.h
    private static volatile boolean failed;
    enum Tracer { NONE, CUDA, OPTIX }
    private static volatile Tracer lastTracer = Tracer.NONE;

    private static final class Detection {
        static final CompletableFuture<Driver> RESULT = CompletableFuture.supplyAsync(CudaPhotoBackend::probe);
    }

    static Availability availability() {
        if (failed) return Availability.UNAVAILABLE;
        var result = Detection.RESULT;
        if (!result.isDone()) return Availability.CHECKING;
        return result.getNow(null) == null ? Availability.UNAVAILABLE : Availability.READY;
    }

    static void afterProbe(Runnable callback) { Detection.RESULT.thenRun(callback); }
    static Tracer lastTracer() { return lastTracer; }

    private static Driver probe() {
        String windows = System.getenv("SystemRoot");
        if (windows == null || !System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows")
                || ADDRESS.byteSize() != 8) return null;
        try (var code = CudaPhotoBackend.class.getResourceAsStream(KERNEL)) {
            if (code == null) return null;
            return new Driver(Path.of(windows,"System32","nvcuda.dll"),code.readAllBytes());
        } catch (IOException | RuntimeException | LinkageError e) {
            LOG.log(System.Logger.Level.DEBUG,"CUDA unavailable",e);
            return null;
        }
    }

    static float[] trace(float[] input, int width, int height, float tanX, float tanY, PhotoPathSettings quality) {
        lastTracer = Tracer.NONE;
        if (!quality.enabled() || availability() != Availability.READY) return null;
        long pixels = (long)width*height;
        if (width < 1 || height < 1 || pixels > MAX_PIXELS || input.length != pixels*PIXEL_FLOATS
                || !(tanX > 0 && tanY > 0 && Float.isFinite(tanX) && Float.isFinite(tanY))) return null;
        try {
            return Detection.RESULT.getNow(null).trace(input,width,height,tanX,tanY,quality);
        } catch (RuntimeException | LinkageError e) {
            failed = true;
            LOG.log(System.Logger.Level.WARNING,"GPU photo path tracing disabled for this session; using CPU",e);
            return null;
        }
    }

    private static final class Driver {
        private final HashMap<String,MethodHandle> calls = new HashMap<>();
        private final byte[] ptx;
        private final int device;

        Driver(Path library, byte[] ptx) {
            this.ptx = ptx;
            var lookup = SymbolLookup.libraryLookup(library,Arena.global());
            bind(lookup,"cuInit",JAVA_INT);
            bind(lookup,"cuDriverGetVersion",ADDRESS);
            bind(lookup,"cuDeviceGetCount",ADDRESS);
            bind(lookup,"cuDeviceGet",ADDRESS,JAVA_INT);
            bind(lookup,"cuDeviceGetAttribute",ADDRESS,JAVA_INT,JAVA_INT);
            bind(lookup,"cuDevicePrimaryCtxRetain",ADDRESS,JAVA_INT);
            bind(lookup,"cuDevicePrimaryCtxRelease_v2",JAVA_INT);
            bind(lookup,"cuCtxPushCurrent_v2",ADDRESS);
            bind(lookup,"cuCtxPopCurrent_v2",ADDRESS);
            bind(lookup,"cuModuleLoadData",ADDRESS,ADDRESS);
            bind(lookup,"cuModuleGetFunction",ADDRESS,ADDRESS,ADDRESS);
            bind(lookup,"cuModuleUnload",ADDRESS);
            bind(lookup,"cuMemGetInfo_v2",ADDRESS,ADDRESS);
            bind(lookup,"cuMemAlloc_v2",ADDRESS,JAVA_LONG);
            bind(lookup,"cuMemFree_v2",JAVA_LONG);
            bind(lookup,"cuMemcpyHtoD_v2",JAVA_LONG,ADDRESS,JAVA_LONG);
            bind(lookup,"cuMemcpyDtoH_v2",ADDRESS,JAVA_LONG,JAVA_LONG);
            bind(lookup,"cuLaunchKernel",ADDRESS,JAVA_INT,JAVA_INT,JAVA_INT,JAVA_INT,JAVA_INT,JAVA_INT,JAVA_INT,
                    ADDRESS,ADDRESS,ADDRESS);
            bind(lookup,"cuStreamCreate",ADDRESS,JAVA_INT);
            bind(lookup,"cuStreamDestroy_v2",ADDRESS);
            bind(lookup,"cuStreamSynchronize",ADDRESS);
            device = findDevice();
        }

        private void bind(SymbolLookup lookup, String name, MemoryLayout... arguments) {
            calls.put(name,Linker.nativeLinker().downcallHandle(lookup.findOrThrow(name),
                    FunctionDescriptor.of(JAVA_INT,arguments)));
        }

        private void call(String name, Object... arguments) {
            int result;
            try {
                result = (int)calls.get(name).invokeWithArguments(arguments);
            } catch (Throwable e) {
                if (e instanceof Error error) throw error;
                throw new IllegalStateException(name,e);
            }
            if (result != 0) throw new IllegalStateException(name+" returned CUDA error "+result);
        }

        private int findDevice() {
            call("cuInit",0);
            try (var arena = Arena.ofConfined()) {
                var value = arena.allocate(JAVA_INT);
                call("cuDriverGetVersion",value);
                if (value.get(JAVA_INT,0) < 12080) throw new IllegalStateException("CUDA 12.8 driver required");
                call("cuDeviceGetCount",value);
                int count = value.get(JAVA_INT,0);
                int selected = -1, best = 6;
                for (int i = 0; i < count; i++) {
                    call("cuDeviceGet",value,i);
                    int candidate = value.get(JAVA_INT,0);
                    call("cuDeviceGetAttribute",value,75,candidate);
                    int major = value.get(JAVA_INT,0);
                    if (major > best) {
                        best = major;
                        selected = candidate;
                    }
                }
                if (selected < 0) throw new IllegalStateException("No supported CUDA device");
                return selected;
            }
        }

        synchronized float[] trace(float[] input, int width, int height, float tanX, float tanY, PhotoPathSettings quality) {
            int size = width*height;
            try (var arena = Arena.ofConfined()) {
                var handle = arena.allocate(ADDRESS);
                MemorySegment module = NULL, stream = NULL;
                long source = 0, output = 0;
                boolean pushed = false;
                call("cuDevicePrimaryCtxRetain",handle,device);
                try {
                    call("cuCtxPushCurrent_v2",handle.get(ADDRESS,0));
                    pushed = true;
                    var free = arena.allocate(JAVA_LONG);
                    var total = arena.allocate(JAVA_LONG);
                    call("cuMemGetInfo_v2",free,total);
                    long inputBytes = (long)input.length*Float.BYTES;
                    long outputBytes = (long)size*OUTPUT_FLOATS*Float.BYTES;
                    if (free.get(JAVA_LONG,0) < RESERVE+inputBytes+outputBytes) return null;

                    call("cuStreamCreate",handle,1);
                    stream = handle.get(ADDRESS,0);

                    var sourcePtr = arena.allocate(JAVA_LONG);
                    var outputPtr = arena.allocate(JAVA_LONG);
                    call("cuMemAlloc_v2",sourcePtr,inputBytes);
                    source = sourcePtr.get(JAVA_LONG,0);
                    call("cuMemAlloc_v2",outputPtr,outputBytes);
                    output = outputPtr.get(JAVA_LONG,0);
                    var host = arena.allocateFrom(JAVA_FLOAT,input);
                    call("cuMemcpyHtoD_v2",source,host,inputBytes);
                    int rt = OptixPhotoBackend.trace(host,source,output,stream,width,height,tanX,tanY,quality);
                    if (rt == OptixPhotoBackend.OVER_BUDGET) return null;
                    if (rt == OptixPhotoBackend.USED) {
                        float[] result = readOutput(arena,output,outputBytes);
                        lastTracer = Tracer.OPTIX;
                        return result;
                    }
                    if (!quality.cudaAcceleration()) return null;

                    var code = arena.allocate(ptx.length+1);
                    code.copyFrom(MemorySegment.ofArray(ptx));
                    call("cuModuleLoadData",handle,code);
                    module = handle.get(ADDRESS,0);
                    call("cuModuleGetFunction",handle,module,arena.allocateFrom("reflectPhoto"));
                    var kernel = handle.get(ADDRESS,0);

                    var start = arena.allocate(JAVA_INT);
                    var end = arena.allocate(JAVA_INT);
                    MemorySegment[] parameters = {sourcePtr,outputPtr,arena.allocateFrom(JAVA_INT,width),
                            arena.allocateFrom(JAVA_INT,height),arena.allocateFrom(JAVA_FLOAT,tanX),arena.allocateFrom(JAVA_FLOAT,tanY),
                            arena.allocateFrom(JAVA_INT,quality.rays()),arena.allocateFrom(JAVA_INT,quality.bounces()),start,end};
                    var arguments = arena.allocate(ADDRESS,parameters.length);
                    for (int i = 0; i < parameters.length; i++) arguments.setAtIndex(ADDRESS,i,parameters[i]);
                    long began = System.nanoTime();
                    int batch = Math.clamp(BATCH*32*3/(quality.rays()*quality.bounces()),THREADS,BATCH);
                    for (int first = 0; first < size; first += batch) {
                        if (System.nanoTime()-began > BUDGET_NS) return null;
                        int last = Math.min(size,first+batch);
                        start.set(JAVA_INT,0,first);
                        end.set(JAVA_INT,0,last);
                        call("cuLaunchKernel",kernel,(last-first+THREADS-1)/THREADS,1,1,THREADS,1,1,0,stream,arguments,NULL);
                        call("cuStreamSynchronize",stream);
                    }
                    float[] result = readOutput(arena,output,outputBytes);
                    lastTracer = Tracer.CUDA;
                    return result;
                } finally {
                    if (!stream.equals(NULL)) cleanup("cuStreamDestroy_v2",stream);
                    if (output != 0) cleanup("cuMemFree_v2",output);
                    if (source != 0) cleanup("cuMemFree_v2",source);
                    if (!module.equals(NULL)) cleanup("cuModuleUnload",module);
                    if (pushed) cleanup("cuCtxPopCurrent_v2",handle);
                    cleanup("cuDevicePrimaryCtxRelease_v2",device);
                }
            }
        }

        private float[] readOutput(Arena arena, long output, long bytes) {
            var result = arena.allocate(bytes,Float.BYTES);
            call("cuMemcpyDtoH_v2",result,output,bytes);
            return result.toArray(JAVA_FLOAT);
        }

        private void cleanup(String name, Object argument) {
            try {
                call(name,argument);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.DEBUG,"CUDA resource release failed",e);
            }
        }
    }
}
