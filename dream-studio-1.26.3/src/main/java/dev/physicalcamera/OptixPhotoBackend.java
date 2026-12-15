package dev.physicalcamera;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/** The optional bridge checks hardware traversal support inside the current CUDA context. */
final class OptixPhotoBackend {
    static final int FALLBACK = 0, USED = 1, OVER_BUDGET = -1;
    private static final int UNAVAILABLE = -2;
    private static final String ASSETS = "/assets/physical_camera/cuda/";
    // The original 2.0.0 DLL used the build machine's AVX-512 instructions. Never load it.
    private static final String BRIDGE = "dream-studio-optix-x64-baseline.dll";
    private static final System.Logger LOG = System.getLogger("physical_camera.cuda");
    private static volatile boolean unavailable;

    private record Backend(MethodHandle trace, MemorySegment ptx, long length) {}

    private static final class Driver {
        static final Backend INSTANCE = load();
    }

    static int trace(MemorySegment host, long input, long output, MemorySegment stream, int width, int height,
                     float tanX, float tanY, PhotoPathSettings quality) {
        if (unavailable) return FALLBACK;
        var backend = Driver.INSTANCE;
        if (backend == null) return FALLBACK;
        try {
            int outcome = (int)backend.trace.invokeExact(host,input,output,stream,backend.ptx,backend.length,
                    width,height,tanX,tanY,quality.rays(),quality.bounces());
            if (outcome != UNAVAILABLE) return outcome;
        } catch (Throwable error) {
            if (error instanceof Error fatal && !(fatal instanceof LinkageError)) throw fatal;
            LOG.log(System.Logger.Level.DEBUG,"OptiX bridge unavailable",error);
        }
        unavailable = true;
        return FALLBACK;
    }

    private static Backend load() {
        String arch = System.getProperty("os.arch", "");
        if (!arch.equalsIgnoreCase("amd64") && !arch.equalsIgnoreCase("x86_64")) return null;
        Path directory = null;
        Path library = null;
        var arena = Arena.ofShared();
        try (var dll = OptixPhotoBackend.class.getResourceAsStream(ASSETS+BRIDGE);
             var device = OptixPhotoBackend.class.getResourceAsStream(ASSETS+"reflections_rt.ptx")) {
            if (dll == null || device == null) {
                arena.close();
                return null;
            }
            directory = Files.createTempDirectory("dream-studio-optix-");
            library = directory.resolve(BRIDGE);
            Files.copy(dll,library);
            var lookup = SymbolLookup.libraryLookup(library,arena);
            var entry = Linker.nativeLinker().downcallHandle(lookup.findOrThrow("dreamStudioOptix"),
                    FunctionDescriptor.of(JAVA_INT,ADDRESS,JAVA_LONG,JAVA_LONG,ADDRESS,ADDRESS,JAVA_LONG,
                            JAVA_INT,JAVA_INT,JAVA_FLOAT,JAVA_FLOAT,JAVA_INT,JAVA_INT));
            byte[] code = device.readAllBytes();
            var ptx = arena.allocate(code.length+1);
            ptx.copyFrom(MemorySegment.ofArray(code));
            Path tempDirectory = directory, tempLibrary = library;
            Runtime.getRuntime().addShutdownHook(new Thread(() -> close(arena,tempDirectory,tempLibrary),"Dream Studio OptiX cleanup"));
            return new Backend(entry,ptx,code.length);
        } catch (IOException | RuntimeException | LinkageError error) {
            close(arena,directory,library);
            LOG.log(System.Logger.Level.DEBUG,"OptiX bridge unavailable",error);
            return null;
        }
    }

    private static void close(Arena arena, Path directory, Path library) {
        try {
            arena.close();
            if (library != null) Files.deleteIfExists(library);
            if (directory != null) Files.deleteIfExists(directory);
        } catch (IOException | RuntimeException error) {
            LOG.log(System.Logger.Level.DEBUG,"Could not clean up the OptiX bridge",error);
        }
    }
}
