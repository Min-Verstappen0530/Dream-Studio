package dev.physicalcamera;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Optional;
import java.util.Properties;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Resolves the baked face's texture and UV frame at the time of the shutter release. */
final class LabPbrMaterials {
    private static final int MAX_MAPS = 96, SAMPLE_SIZE = 256, MAX_TEXTURE_PIXELS = 2048*2048;
    private static final int MAX_PNG_BYTES = 20*1024*1024;
    // Complex indices of refraction for labPBR IDs 230–237, in RGB order.
    private static final double[][] METALS = {
        {2.9114,2.9497,2.5845,3.0893,2.9318,2.7670},
        {.18299,.42108,1.3734,3.4242,2.3459,1.7704},
        {1.3456,.96521,.61722,7.4746,6.3995,5.3031},
        {3.1071,3.1812,2.3230,3.3314,3.3291,3.1350},
        {.27105,.67693,1.3164,3.6092,2.6248,2.2921},
        {1.9100,1.8300,1.4400,3.5100,3.4000,3.1800},
        {2.3757,2.0847,1.8453,4.2655,3.7153,3.1365},
        {.15943,.14512,.13547,3.9291,3.1900,2.3808}
    };
    private static final double[][] METAL_F0 = new double[METALS.length][3];
    static {
        for (int metal = 0; metal < METALS.length; metal++) {
            for (int band = 0; band < 3; band++) {
                double n = METALS[metal][band], k = METALS[metal][band+3];
                METAL_F0[metal][band] = 1-4*n/((n+1)*(n+1)+k*k);
            }
        }
    }

    private enum Encoding { CURRENT, LEGACY, UNDECLARED, OTHER }
    private final ResourceManager resources;
    private final BlockStateModelSet models;
    private final HashMap<Identifier,Optional<Maps>> textures = new HashMap<>();
    private final IdentityHashMap<BakedQuad,Optional<Face>> quads = new IdentityHashMap<>();
    private final HashMap<String,Encoding> encodings = new HashMap<>();
    private final ArrayList<BlockStateModelPart> parts = new ArrayList<>();
    private final RandomSource random = RandomSource.create();
    private int mapCount;

    LabPbrMaterials(ResourceManager resources, BlockStateModelSet models) {
        this.resources = resources;
        this.models = models;
    }

    Face face(BlockState state, BlockPos position, Direction side) {
        var model = models.get(state);
        if (model == null) return null;
        parts.clear();
        random.setSeed(state.getSeed(position));
        model.collectParts(random,parts);
        for (var part : parts) {
            for (var quad : part.getQuads(side)) {
                var face = face(quad,side);
                if (face != null) return face;
            }
            for (var quad : part.getQuads(null)) {
                if (quad.direction() != side) continue;
                var face = face(quad,side);
                if (face != null) return face;
            }
        }
        return null;
    }

    private Face face(BakedQuad quad, Direction side) {
        if (quad.direction() != side || quad.materialInfo().layer() != ChunkSectionLayer.SOLID) return null;
        return quads.computeIfAbsent(quad,ignored -> Optional.ofNullable(bakeFace(quad,side))).orElse(null);
    }

    private Face bakeFace(BakedQuad quad, Direction side) {
        var sprite = quad.materialInfo().sprite();
        if (sprite.contents().isAnimated()) return null;
        Vec3 normal = new Vec3(side.getStepX(),side.getStepY(),side.getStepZ());
        double plane = side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
        for (int i = 0; i < 4; i++) {
            var vertex = quad.position(i);
            if (Math.abs(new Vec3(vertex).dot(normal)-plane) > 1e-5) return null;
        }
        Vec3 a = new Vec3(quad.position0()), b = new Vec3(quad.position1()).subtract(a);
        Vec3 c = new Vec3(quad.position3()).subtract(a);
        // Full square boundary faces only, so the material plane agrees with the visible world depth.
        if (Math.abs(b.cross(c).dot(normal)) < .999 || Math.abs(b.dot(c)) > 1e-5
                || Math.abs(b.lengthSqr()-1) > 1e-5 || Math.abs(c.lengthSqr()-1) > 1e-5
                || a.add(b).add(c).distanceToSqr(new Vec3(quad.position2())) > 1e-10) return null;
        for (int i = 0; i < 4; i++) {
            var vertex = quad.position(i);
            if (vertex.x() < -1e-5 || vertex.x() > 1.00001 || vertex.y() < -1e-5
                    || vertex.y() > 1.00001 || vertex.z() < -1e-5 || vertex.z() > 1.00001) return null;
        }
        float u0 = sprite.getU0(), v0 = sprite.getV0();
        double w = sprite.getU1()-u0, h = sprite.getV1()-v0;
        if (!(w > 0 && h > 0)) return null;
        double u = (UVPair.unpackU(quad.packedUV0())-u0)/w;
        double v = (UVPair.unpackV(quad.packedUV0())-v0)/h;
        double ub = (UVPair.unpackU(quad.packedUV1())-u0)/w-u;
        double vb = (UVPair.unpackV(quad.packedUV1())-v0)/h-v;
        double uc = (UVPair.unpackU(quad.packedUV3())-u0)/w-u;
        double vc = (UVPair.unpackV(quad.packedUV3())-v0)/h-v;
        double det = ub*vc-vb*uc;
        if (Math.abs(det) < 1e-6) return null;
        Vec3 tangent = b.scale(vc/det).add(c.scale(-vb/det)).normalize();
        // labPBR uses DirectX normals. Positive green points along increasing PNG V.
        Vec3 bitangent = b.scale(-uc/det).add(c.scale(ub/det)).normalize();
        var maps = textures.computeIfAbsent(sprite.contents().name(),
                ignored -> Optional.ofNullable(findMaps(sprite))).orElse(null);
        return maps == null ? null : new Face(a,b,c,normal,tangent,bitangent,u,v,ub,vb,uc,vc,
                quad.materialInfo().isTinted() ? quad.materialInfo().tintIndex() : -1,maps);
    }

    private Maps findMaps(TextureAtlasSprite sprite) {
        if (mapCount >= MAX_MAPS) return null;
        var name = sprite.contents().name();
        var base = resources.getResource(texture(name,"")).orElse(null);
        var spec = resources.getResource(texture(name,"_s")).orElse(null);
        if (base == null) return null;
        var encoding = spec != null && base.sourcePackId().equals(spec.sourcePackId())
                ? encodings.computeIfAbsent(spec.sourcePackId(),ignored -> encoding(spec,name)) : Encoding.OTHER;
        var normal = encoding == Encoding.OTHER ? null : resources.getResource(texture(name,"_n"))
                .filter(resource -> resource.sourcePackId().equals(base.sourcePackId())).orElse(null);
        mapCount++;
        return new Maps(base,encoding == Encoding.OTHER ? null : spec,normal,
                sprite.contents().width(),sprite.contents().height(),encoding == Encoding.LEGACY);
    }

    private static Identifier texture(Identifier sprite, String suffix) {
        return sprite.withPath(path -> "textures/"+path+suffix+".png");
    }

    private static Encoding encoding(Resource resource, Identifier sprite) {
        var properties = resource.source().getResource(PackType.CLIENT_RESOURCES,
                sprite.withPath("textures/texture.properties"));
        if (properties == null) return Encoding.UNDECLARED;
        try (var stream = properties.get()) {
            var parsed = new Properties();
            parsed.load(new java.io.ByteArrayInputStream(stream.readNBytes(8192)));
            var format = parsed.getProperty("format","").trim().toLowerCase(java.util.Locale.ROOT);
            return switch (format) {
                case "" -> Encoding.UNDECLARED;
                case "lab-pbr", "lab-pbr/1.3" -> Encoding.CURRENT;
                case "lab-pbr/1.2" -> Encoding.LEGACY;
                default -> Encoding.OTHER;
            };
        } catch (IllegalArgumentException | IOException error) {
            return Encoding.OTHER;
        }
    }

    record Face(Vec3 origin, Vec3 b, Vec3 c, Vec3 normal, Vec3 tangent, Vec3 bitangent,
                double u, double v, double ub, double vb, double uc, double vc, int tint, Maps maps) {}

    /** Resolved on the photo-processing thread, outside the render loop. */
    static final class Maps {
        private final Resource base, specular, normals;
        private final int width, height;
        private final boolean legacy;
        private boolean prepared;
        private Raster spec, normal, colour;

        Maps(Resource base, Resource specular, Resource normals, int width, int height, boolean legacy) {
            this.base = base;
            this.specular = specular;
            this.normals = normals;
            this.width = width;
            this.height = height;
            this.legacy = legacy;
        }

        boolean prepare() {
            if (!prepared) {
                prepared = true;
                colour = load(base,width,height);
                spec = load(specular,width,height);
                if (spec != null) normal = load(normals,width,height);
            }
            return spec != null;
        }

        int albedo(double u, double v) {
            prepare();
            if (colour == null) return -1;
            int value = colour.sample(u,v);
            return value>>>24 >= 250 ? value&0xffffff : -1;
        }

        float emission(double u, double v) {
            if (!prepare()) return 0;
            int value = spec.sample(u,v)>>>24;
            return value == 255 ? 0 : value/254f;
        }

        boolean write(float[] pixels, int index, double u, double v, Vec3 geometric, Vec3 tangent, Vec3 bitangent) {
            if (!prepare()) return false;
            int detail = spec.sample(u,v);
            int f0 = (detail >>> 8)&255;
            // Dark matte materials still keep their small dielectric Fresnel response.
            double red = reflectance(f0,legacy,0), green = reflectance(f0,legacy,1), blue = reflectance(f0,legacy,2);
            if (f0 >= 230) {
                int albedo = colour != null ? colour.sample(u,v) : 0xffbcbcbc;
                red *= Z8Frame.linearRgb(albedo,0);
                green *= Z8Frame.linearRgb(albedo,1);
                blue *= Z8Frame.linearRgb(albedo,2);
            }
            double gloss = ((detail >>> 16)&255)/255.0;
            pixels[index+8] = (float)Math.max(.015,(1-gloss)*(1-gloss));
            pixels[index+9] = (float)red;
            pixels[index+10] = (float)green;
            pixels[index+11] = (float)blue;
            Vec3 shade = geometric;
            if (normal != null) {
                int value = normal.sample(u,v);
                double tx = normalComponent((value >>> 16)&255), ty = normalComponent((value >>> 8)&255);
                double tz = Math.sqrt(Math.max(.04,1-tx*tx-ty*ty));
                shade = geometric.scale(tz).add(tangent.scale(tx)).add(bitangent.scale(ty)).normalize();
            }
            pixels[index+2] = (float)shade.x;
            pixels[index+3] = (float)shade.y;
            pixels[index+4] = (float)shade.z;
            return true;
        }
    }

    static double reflectance(int green, boolean legacy, int band) {
        if (green >= 230) return green < 238 ? METAL_F0[green-230][band] : 1;
        double value = green/255.0;
        return legacy ? value*value : value;
    }

    private static double normalComponent(int value) {
        return value == 128 ? 0 : value*(2.0/255)-1;
    }

    private record Raster(int width, int height, int[] pixels) {
        int sample(double u, double v) {
            int x = Math.clamp((int)(u*width),0,width-1), y = Math.clamp((int)(v*height),0,height-1);
            return pixels[y*width+x];
        }

    }

    private static Raster load(Resource resource, int width, int height) {
        if (resource == null || (long)width*height > MAX_TEXTURE_PIXELS) return null;
        try (var stream = resource.open()) {
            byte[] bytes = stream.readNBytes(MAX_PNG_BYTES+1);
            if (bytes.length < 33 || bytes.length > MAX_PNG_BYTES) return null;
            var header = ByteBuffer.wrap(bytes);
            if (header.getLong() != 0x89504e470d0a1a0aL || header.getInt(16) != width || header.getInt(20) != height) return null;
            try (var image = NativeImage.read(bytes)) {
                int w = Math.min(width,SAMPLE_SIZE), h = Math.min(height,SAMPLE_SIZE);
                int[] pixels = new int[w*h];
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) pixels[y*w+x] = image.getPixel((2*x+1)*width/(2*w),(2*y+1)*height/(2*h));
                }
                return new Raster(w,h,pixels);
            }
        } catch (IOException | RuntimeException error) {
            // A missing, malformed or concurrently reloaded texture has no material override.
            return null;
        }
    }
}
