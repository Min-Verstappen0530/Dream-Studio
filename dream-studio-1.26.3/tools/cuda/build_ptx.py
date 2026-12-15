"""Build the bundled PTX using NVIDIA's Windows NVRTC 12.8 redistributable."""

import argparse
import ctypes as c
import os
from pathlib import Path
import subprocess
import tempfile


def build(toolkit, source, output, includes):
    previous = Path.cwd()
    with os.add_dll_directory(toolkit):
        # NVRTC loads its builtins DLL by name inside the compiler.
        os.chdir(toolkit)
        try:
            compiler = c.CDLL(str(toolkit / "nvrtc64_120_0.dll"))
            compile_program(compiler, source, output, includes)
        finally:
            os.chdir(previous)


def compile_program(compiler, source, output, includes):
    program = c.c_void_p()
    pointer, string, integer = c.c_void_p, c.c_char_p, c.c_int

    def call(name, types, *args):
        fn = getattr(compiler, "nvrtc" + name)
        fn.argtypes = types
        fn.restype = integer
        return fn(*args)

    flags = [b"--gpu-architecture=compute_70", b"--std=c++17"]
    flags.extend(f"--include-path={path}".encode() for path in (source.parent, *includes))
    options = (string * len(flags))(*flags)
    error = call("CreateProgram", [c.POINTER(pointer), string, string, integer, pointer, pointer],
                 c.byref(program), source.read_bytes(), source.name.encode(), 0, None, None)
    if error:
        raise RuntimeError(f"NVRTC could not create the program ({error})")
    try:
        error = call("CompileProgram", [pointer, integer, c.POINTER(string)], program, len(options), options)
        if error:
            size = c.c_size_t()
            call("GetProgramLogSize", [pointer, c.POINTER(c.c_size_t)], program, c.byref(size))
            log = c.create_string_buffer(size.value)
            call("GetProgramLog", [pointer, pointer], program, log)
            raise RuntimeError(log.value.decode(errors="replace"))
        size = c.c_size_t()
        if call("GetPTXSize", [pointer, c.POINTER(c.c_size_t)], program, c.byref(size)):
            raise RuntimeError("NVRTC did not produce PTX")
        ptx = c.create_string_buffer(size.value)
        if call("GetPTX", [pointer, pointer], program, ptx):
            raise RuntimeError("Could not read the compiled PTX")
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_bytes(ptx.value)
    finally:
        call("DestroyProgram", [c.POINTER(pointer)], c.byref(program))


def build_bridge(zig, here, optix, cuda_headers, out):
    with tempfile.TemporaryDirectory(dir=out) as temporary:
        library = Path(temporary) / "dream-studio-optix-x64-baseline.dll"
        # Pin the host ISA for the bridge and Zig's linked runtime, independent of the build PC.
        subprocess.run([str(zig), "c++", "-target", "x86_64-windows-gnu", "-mcpu=baseline",
                        "-shared", "-O2", "-std=c++17", "-DNOMINMAX",
                        "-I" + str(optix), "-I" + str(cuda_headers), str(here / "optix_photo.cpp"),
                        "-lcfgmgr32", "-o", str(library)], check=True)
        library.replace(out / library.name)
    header = (optix / "optix_stubs.h").read_text(encoding="utf-8")
    license_text = header.split("*/", 1)[0].splitlines()[1:]
    (out / "OptiX-headers-license.txt").write_text(
        "\n".join(line.strip().removeprefix("*").removeprefix(" ") for line in license_text).strip() + "\n",
        encoding="utf-8",
    )


if __name__ == "__main__":
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("nvrtc", type=Path, help="Directory with the NVRTC and builtins DLLs")
    args.add_argument("--optix", type=Path, help="OptiX SDK include directory")
    args.add_argument("--cuda-headers", type=Path, help="CUDA include directory")
    args.add_argument("--zig", type=Path, help="Compile the optional Windows OptiX bridge with Zig")
    here = Path(__file__).resolve().parent
    options = args.parse_args()
    if options.zig and not (options.optix and options.cuda_headers):
        args.error("--zig requires --optix and --cuda-headers")
    out = here.parents[1] / "src/main/resources/assets/physical_camera/cuda"
    build(options.nvrtc.resolve(), here / "reflections.cu", out / "reflections.ptx", ())
    if options.optix:
        paths = (options.optix.resolve(),)
        if options.cuda_headers:
            paths += (options.cuda_headers.resolve(),)
        build(options.nvrtc.resolve(), here / "reflections_rt.cu", out / "reflections_rt.ptx", paths)
    if options.zig:
        build_bridge(options.zig.resolve(), here, options.optix.resolve(), options.cuda_headers.resolve(), out)
