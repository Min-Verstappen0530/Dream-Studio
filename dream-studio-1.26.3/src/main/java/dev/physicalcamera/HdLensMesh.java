package dev.physicalcamera;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.core.Direction;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** A lightweight model recipe. Only visible mounts own decoded geometry. */
public final class HdLensMesh {
    public interface Target {
        void physicalCamera$attach(HdLensMesh mesh);
    }

    private static final float POSITION_SCALE = .1f / 16;
    private static final float UV_SCALE = 1f / 65535;
    private static final long IDLE_NANOS = 10_000_000_000L;
    private static final Map<Mount,Parts> ACTIVE = new HashMap<>();
    private static final System.Logger LOGGER = System.getLogger(HdLensMesh.class.getName());

    // Sprite identities belong to the current atlas. A resource reload gets fresh geometry.
    private record Mount(String texture, boolean mounted, BakedQuad.MaterialInfo opaque,
                         BakedQuad.MaterialInfo glass, BakedQuad.MaterialInfo coating) {}
    private record Variant(int part, QuadCollection base) {}
    private final Mount mount;
    private final Variant variant;

    public HdLensMesh(String texture, boolean mounted, int part, QuadCollection base,
                      BakedQuad.MaterialInfo opaque, BakedQuad.MaterialInfo glass, BakedQuad.MaterialInfo coating) {
        mount = new Mount(texture,mounted,opaque,glass,coating);
        variant = new Variant(part,base);
    }

    public static boolean isMeshTexture(String path) {
        return switch (path) {
            case "item/z8_hd", "item/z14_hd", "item/z24_hd", "item/z100_hd", "item/z600_hd",
                 "item/z8_hd_glass", "item/z14_hd_glass", "item/z24_hd_glass", "item/z100_hd_glass", "item/z600_hd_glass" -> true;
            default -> false;
        };
    }

    public static synchronized void trim() {
        if (ACTIVE.isEmpty()) return;
        long now = System.nanoTime();
        ACTIVE.values().removeIf(parts -> now - parts.lastUse > IDLE_NANOS);
    }

    public HdMeshLayer layer() {
        synchronized (HdLensMesh.class) {
            Parts parts = ACTIVE.computeIfAbsent(mount,HdLensMesh::load);
            parts.lastUse = System.nanoTime();
            var layer = parts.layers.get(variant);
            if (layer == null) {
                layer = parts.combine(variant);
                parts.layers.put(variant,layer);
            }
            return layer;
        }
    }

    private static final class Parts {
        // Opaque fixed/front/sleeve followed by the same three glass sections.
        final List<List<BakedQuad>> sections = new ArrayList<>(6);
        final Map<Variant,HdMeshLayer> layers = new HashMap<>();
        long lastUse;

        HdMeshLayer combine(Variant variant) {
            var groups = new ArrayList<List<BakedQuad>>();
            groups.add(variant.base.getAll());
            for (int layer : new int[]{0,3}) {
                if (sections.isEmpty()) break;
                if (variant.part >= 0) {
                    groups.add(sections.get(layer+variant.part));
                } else {
                    groups.add(sections.get(layer));
                    groups.add(sections.get(layer+(variant.part == -2 ? 2 : 1)));
                }
            }
            int count = groups.stream().mapToInt(List::size).sum();
            var quads = new ArrayList<BakedQuad>(count);
            var min = new Vector3f(Float.POSITIVE_INFINITY);
            var max = new Vector3f(Float.NEGATIVE_INFINITY);
            for (var group : groups) {
                for (var quad : group) {
                    quads.add(quad);
                    for (int i = 0; i < 4; i++) {
                        Vector3fc point = quad.position(i);
                        min.min(point);
                        max.max(point);
                    }
                }
            }
            var corners = new Vector3fc[count == 0 ? 0 : 8];
            for (int i = 0; i < corners.length; i++) {
                corners[i] = new Vector3f((i&1)==0 ? min.x : max.x,(i&2)==0 ? min.y : max.y,(i&4)==0 ? min.z : max.z);
            }
            return new HdMeshLayer(quads,corners);
        }
    }

    private static Parts load(Mount mount) {
        String name = mount.texture.substring("item/".length());
        String resource = "/assets/physical_camera/models/mesh/"+name+".bin";
        try (var data = HdLensMesh.class.getResourceAsStream(resource)) {
            if (data == null) throw new IOException("Missing "+resource);
            var in = new DataInputStream(new BufferedInputStream(data));
            if (in.readInt() != 0x44534c33) throw new IOException("Invalid model header");
            int[] counts = new int[6];
            int remaining = name.equals("z600_hd") ? 1_100_000 : 800_000;
            for (int i = 0; i < counts.length; i++) {
                int count = in.readInt();
                if (count < 0 || count > remaining) throw new IOException("Invalid model size");
                counts[i] = count;
                remaining -= count;
            }
            var decoder = new Decoder(mount);
            var parts = new Parts();
            for (int i = 0; i < counts.length; i++) {
                parts.sections.add(decoder.read(in,counts[i],i >= 3));
            }
            if (in.read() != -1) throw new IOException("Unexpected trailing mesh data");
            return parts;
        } catch (IOException error) {
            LOGGER.log(System.Logger.Level.ERROR,"Could not load "+resource,error);
            return new Parts();
        }
    }

    /** Stream the original float positions and unsigned 16-bit UVs directly into shared faces. */
    private static final class Decoder {
        private static final int FACE_BYTES = 4 * (3*Float.BYTES + 2*Short.BYTES);
        private final ByteBuffer block = ByteBuffer.allocate(1024*FACE_BYTES);
        private final Vector3f[] recent = new Vector3f[65536];
        private final Vector3f[] points = new Vector3f[4];
        private final long[] uv = new long[4];
        private final Vector3f normal = new Vector3f(), edge = new Vector3f();
        private final Mount mount;
        private final float x, y, z;

        Decoder(Mount mount) {
            this.mount = mount;
            x = (mount.mounted ? 6.47f : 8) / 16;
            y = (mount.mounted ? 6.69f : 8) / 16;
            float flange = switch (mount.texture) {
                case "item/z14_hd" -> 14.02f;
                case "item/z24_hd" -> 13.69f;
                case "item/z100_hd" -> 19.1f;
                case "item/z600_hd" -> 29.85f;
                default -> 5.50f;
            };
            z = (mount.mounted ? 5.50f : flange) / 16;
        }

        // Cache hits share an immutable position. Collisions only replace a cache entry.
        private Vector3f position(float x, float y, float z) {
            int hash = (Float.floatToRawIntBits(x)*31 + Float.floatToRawIntBits(y))*31 + Float.floatToRawIntBits(z);
            int slot = (hash ^ (hash >>> 16)) & (recent.length-1);
            var point = recent[slot];
            if (point == null || !point.equals(x,y,z)) recent[slot] = point = new Vector3f(x,y,z);
            return point;
        }

        List<BakedQuad> read(DataInputStream input, int count, boolean glass) throws IOException {
            var material = glass ? mount.glass : mount.opaque;
            if (count == 0 || material == null) {
                input.skipNBytes((long)count*FACE_BYTES);
                return List.of();
            }
            var result = new ArrayList<BakedQuad>(count);
            var sprite = material.sprite();
            while (count > 0) {
                int faces = Math.min(count,block.capacity()/FACE_BYTES);
                input.readFully(block.array(),0,faces*FACE_BYTES);
                block.clear();
                for (int q = 0; q < faces; q++) {
                    var face = material;
                    for (int i = 0; i < 4; i++) {
                        float pz = z + block.getFloat()*POSITION_SCALE;
                        float px = x + block.getFloat()*POSITION_SCALE;
                        float py = y + block.getFloat()*POSITION_SCALE;
                        points[i] = position(px,py,pz);
                        float u = (block.getShort() & 0xffff)*UV_SCALE;
                        float v = 1-(block.getShort() & 0xffff)*UV_SCALE;
                        uv[i] = UVPair.pack(sprite.getU(u),sprite.getV(v));
                        if (glass && i == 0 && HdGlassCoating.isOptical(u,v)) face = mount.coating;
                    }
                    points[1].sub(points[0],normal).cross(points[2].sub(points[0],edge));
                    if (normal.lengthSquared() < 1e-24f) {
                        points[2].sub(points[0],normal).cross(points[3].sub(points[0],edge));
                        if (normal.lengthSquared() < 1e-24f) continue;
                    }
                    result.add(new BakedQuad(points[0],points[1],points[2],points[3],uv[0],uv[1],uv[2],uv[3],
                            Direction.getApproximateNearest(normal.x,normal.y,normal.z),face));
                }
                count -= faces;
            }
            return result;
        }
    }
}
