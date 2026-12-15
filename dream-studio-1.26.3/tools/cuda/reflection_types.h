#pragma once

struct Pixel {
    float depth, reflector;
    float nx, ny, nz;
    float r, g, b;
    float roughness, f0r, f0g, f0b;
    float gx, gy, gz;
    float sky, sun, local, emission;
};
static_assert(sizeof(Pixel) == 19*sizeof(float), "Java photo pixel layout");

struct Reflection {
    float r, g, b, valid, sr, sg, sb, occlusion;
};

struct Triangle {
    unsigned int a, b, c;
};

struct RtParameters {
    const Pixel* pixels;
    Reflection* output;
    const Triangle* triangles;
    unsigned long long scene;
    int width, height, rays, bounces, start, end;
    float tanX, tanY;
};
