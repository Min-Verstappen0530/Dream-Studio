#pragma once

#include "reflection_types.h"

struct Vec {
    float x, y, z;
    __device__ Vec operator+(Vec b) const { return {x+b.x,y+b.y,z+b.z}; }
    __device__ Vec operator-(Vec b) const { return {x-b.x,y-b.y,z-b.z}; }
    __device__ Vec operator*(float s) const { return {x*s,y*s,z*s}; }
    __device__ Vec operator*(Vec b) const { return {x*b.x,y*b.y,z*b.z}; }
};

__device__ float dot(Vec a, Vec b) { return a.x*b.x+a.y*b.y+a.z*b.z; }
__device__ Vec cross(Vec a, Vec b) { return {a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x}; }
__device__ Vec unit(Vec a) { return a*rsqrtf(fmaxf(dot(a,a),1e-10f)); }
__device__ float maximum(Vec v) { return fmaxf(v.x,fmaxf(v.y,v.z)); }

__device__ float random(unsigned int& state) {
    state ^= state << 13;
    state ^= state >> 17;
    state ^= state << 5;
    return (state>>8)*(1.0f/16777216);
}

__device__ Vec hemisphere(Vec n, unsigned int& seed) {
    Vec t = unit(cross(fabsf(n.z) < .999f ? Vec{0,0,1} : Vec{0,1,0},n));
    Vec b = cross(n,t);
    float r2 = random(seed), azimuth = 6.283185307f*random(seed), s, c;
    sincosf(azimuth,&s,&c);
    float r = sqrtf(r2);
    return t*(r*c)+b*(r*s)+n*sqrtf(1-r2);
}

// GGX visible-normal sampling, using the shading normal and the view direction.
__device__ Vec visibleNormal(Vec view,Vec normal,float alpha,unsigned int& seed) {
    Vec tangent = unit(cross(fabsf(normal.z) < .999f ? Vec{0,0,1} : Vec{0,1,0},normal));
    Vec bitangent = cross(normal,tangent);
    Vec stretched = unit({alpha*dot(view,tangent),alpha*dot(view,bitangent),dot(view,normal)});
    float radial = stretched.x*stretched.x+stretched.y*stretched.y;
    Vec t = radial > 1e-8f ? Vec{-stretched.y,stretched.x,0}*rsqrtf(radial) : Vec{1,0,0};
    Vec b = cross(stretched,t);
    float radius = sqrtf(random(seed)), angle = 6.283185307f*random(seed), s, c;
    sincosf(angle,&s,&c);
    float x = radius*c, y = radius*s, blend = .5f*(1+stretched.z);
    y = (1-blend)*sqrtf(fmaxf(0,1-x*x))+blend*y;
    Vec h = t*x+b*y+stretched*sqrtf(fmaxf(0,1-x*x-y*y));
    return unit(tangent*(alpha*h.x)+bitangent*(alpha*h.y)+normal*fmaxf(0,h.z));
}

__device__ Vec point(int i,int width,int height,float tanX,float tanY,float z) {
    return {(2*(i%width+.5f)/width-1)*tanX*z,(1-2*(i/width+.5f)/height)*tanY*z,z};
}

__device__ Vec diffuseSource(Pixel p) {
    return (Vec{1,.93f,.82f}*p.sun+Vec{1,.74f,.50f}*p.local+Vec{.8f,.91f,1}*p.sky)
            *Vec{1-p.f0r,1-p.f0g,1-p.f0b}+Vec{1,1,1}*p.emission;
}

__device__ Vec fresnel(Pixel p, float cosine) {
    float g = 1-fminf(1,fmaxf(0,cosine)), g2 = g*g, f = g2*g2*g;
    return {p.f0r+(1-p.f0r)*f,p.f0g+(1-p.f0g)*f,p.f0b+(1-p.f0b)*f};
}

template<class Intersect>
__device__ Vec path(const Pixel* pixels, int index, int width, int height,float tanX,float tanY,
                    int bounces, bool specular, unsigned int& seed, float& obscured, Intersect intersect) {
    Pixel surface = pixels[index];
    Vec launch = point(index,width,height,tanX,tanY,surface.reflector);
    Vec direction = unit(launch);
    Vec throughput = {1,1,1}, energy = {};
    for (int b = 0; b < bounces; b++) {
        Vec geom = {surface.gx,surface.gy,surface.gz}, normal = {surface.nx,surface.ny,surface.nz};
        if (dot(direction,normal) > -.01f) normal = geom;
        Vec f = fresnel(surface,-dot(direction,normal));
        if (b != 0) {
            energy = energy+(diffuseSource(surface)*Vec{surface.r,surface.g,surface.b})*throughput;
            float chance = fminf(.9f,fmaxf(.12f,maximum(f)));
            specular = random(seed) < chance;
            throughput = throughput*(1/(specular ? chance : 1-chance));
        }
        if (specular) {
            Vec half = visibleNormal(direction*(-1),normal,surface.roughness,seed);
            f = fresnel(surface,-dot(direction,half));
            direction = direction-half*(2*dot(direction,half));
            float cosine = dot(direction,normal), alpha2 = surface.roughness*surface.roughness;
            if (cosine <= 0) break;
            float smith = 2*cosine/(cosine+sqrtf(alpha2+(1-alpha2)*cosine*cosine));
            throughput = throughput*f*smith;
        } else {
            direction = hemisphere(normal,seed);
            throughput = throughput*(Vec{1,1,1}-f);
            // The receiver's diffuse albedo is applied at full photo resolution.
            if (b != 0) throughput = throughput*Vec{surface.r,surface.g,surface.b};
        }
        if (dot(direction,geom) <= .001f || maximum(throughput) < .002f) break;
        int hit = intersect(launch+geom*.026f,direction,index);
        if (hit < 0) break;
        Pixel next = pixels[hit];
        if (b == 0 && !specular) {
            float z = next.reflector > 0 ? next.reflector : next.depth;
            Vec separation = point(hit,width,height,tanX,tanY,z)-launch;
            float distance = sqrtf(dot(separation,separation));
            obscured += fmaxf(0,1-distance/2.5f);
            throughput = throughput*fmaxf(0,1-distance/8.f);
        }
        surface = next;
        // A visible depth surface with unknown material can obstruct light.
        if (surface.reflector <= 0) break;
        if (b+1 == bounces) {
            energy = energy+throughput*(diffuseSource(surface)*Vec{surface.r,surface.g,surface.b});
            break;
        }
        launch = point(hit,width,height,tanX,tanY,surface.reflector);
        index = hit;
    }
    return energy;
}

template<class Intersect>
__device__ Reflection shade(const Pixel* pixels, int index, int width, int height,
                            float tanX, float tanY, int rays, int bounces, Intersect intersect) {
    Pixel surface = pixels[index];
    if (surface.reflector <= 0) return {};
    unsigned int seed = ((unsigned int)index+1)*747796405u|1u;
    Vec diffuse = {}, specular = {};
    float obscured = 0;
    int specularRays = max(1,rays/4), diffuseRays = max(1,rays-specularRays);
    for (int i = 0; i < diffuseRays; i++) {
        diffuse = diffuse+path(pixels,index,width,height,tanX,tanY,bounces,false,seed,obscured,intersect);
    }
    for (int i = 0; i < specularRays; i++) {
        specular = specular+path(pixels,index,width,height,tanX,tanY,bounces,true,seed,obscured,intersect);
    }
    diffuse = diffuse*(1.f/diffuseRays);
    specular = specular*(1.f/specularRays);
    return {diffuse.x,diffuse.y,diffuse.z,1,specular.x,specular.y,specular.z,obscured/diffuseRays};
}
