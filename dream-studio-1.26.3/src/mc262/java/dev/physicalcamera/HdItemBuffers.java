package dev.physicalcamera;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Vector4f;
import org.slf4j.LoggerFactory;

/** Render-thread cache for detailed item quads, in the item's local coordinates. */
public final class HdItemBuffers {
    private static final long LIMIT = 384L*1024*1024;
    private static final long SUPERTELEPHOTO_LIMIT = 576L*1024*1024;
    private static final long IDLE_NANOS = 2_000_000_000L;
    private static final Map<Key,Entry> ENTRIES = new LinkedHashMap<>(16,.75f,true);
    private static long size;
    private static Object models;
    private static boolean unavailable;
    // RenderType.prepare() can apply render-pack specific state. Only replace its color input.
    private static Vector4f drawTint;

    private record Key(List<BakedQuad> geometry, VertexFormat format, int light, int overlay) {
        @Override public int hashCode() {
            return 31*System.identityHashCode(geometry)+31*format.hashCode()+light+31*overlay;
        }
        @Override public boolean equals(Object other) {
            return other instanceof Key key && key.geometry == geometry && key.format.equals(format)
                    && key.light == light && key.overlay == overlay;
        }
    }

    private record Part(RenderType renderType, boolean coating) {}
    private record Batch(Part part, GpuBuffer vertices, int indices) {}
    private static final class Entry {
        final List<Batch> batches;
        final long bytes;
        long lastUsed;
        Entry(List<Batch> batches, long bytes, long lastUsed) {
            this.batches = batches;
            this.bytes = bytes;
            this.lastUsed = lastUsed;
        }
        void close() { batches.forEach(batch -> batch.vertices.close()); }
    }

    public record Draw(Batch batch, PreparedRenderType renderType) {
        public void execute() {
            var topology = batch.part.renderType.primitiveTopology();
            var indices = RenderSystem.getSequentialBuffer(topology);
            var geometry = new StagedVertexBuffer.ExecuteInfo(batch.vertices,null,indices.type(),0,0,batch.indices);
            renderType.drawFromBuffer(geometry);
        }
    }

    private HdItemBuffers() {}

    public static Vector4f drawTint() { return drawTint; }

    public static List<Draw> prepare(ItemFeatureRenderer.Submit item) {
        if (item.foilType() != ItemStackRenderState.FoilType.NONE
                || item.displayContext() == ItemDisplayContext.GUI || item.tintLayers().length > 1
                || item.quads().size() < 4096) return null;
        var sprite = item.quads().getLast().materialInfo().sprite().contents().name();
        if (!sprite.getNamespace().equals("physical_camera")
                || !(HdLensMesh.isMeshTexture(sprite.getPath()) || isImportedLensTexture(sprite.getPath()))) return null;
        // The vanilla feature path can terminate in the graphics driver with persistent buffers.
        // Use this path only while Iris is running a shader pack.
        if (IrisCompatibility.packState() != IrisCompatibility.PackState.ACTIVE) return null;
        var renderType = item.quads().getFirst().materialInfo().itemRenderType();
        var current = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
        if (models != current) {
            close();
            models = current;
        }
        if (unavailable) return null;
        try {
            var format = renderType.format();
            var key = new Key(item.quads(),format,lightCell(item.lightCoords()),item.overlayCoords());
            long now = System.nanoTime();
            var entry = ENTRIES.get(key);
            if (entry == null) entry = nearest(key,16);
            if (entry == null) {
                long estimate = (long)item.quads().size()*4*format.getVertexSize();
                // The full Z 600 mm shell needs room for the world and shader passes at the same time.
                long limit = switch (sprite.getPath()) {
                    case "item/z600_hd", "item/z600_hd_glass" -> SUPERTELEPHOTO_LIMIT;
                    default -> LIMIT;
                };
                if (!makeRoom(estimate,now,limit)) {
                    entry = nearest(key,255);
                    if (entry == null) return null;
                }
                if (entry == null) {
                entry = upload(key,now);
                if (!makeRoom(entry.bytes,now,limit)) {
                    entry.close();
                    return null;
                }
                ENTRIES.put(key,entry);
                size += entry.bytes;
                LoggerFactory.getLogger("physical_camera").debug("Uploaded {} item faces to persistent buffers",item.quads().size());
                }
            }
            entry.lastUsed = now;
            var draws = new ArrayList<Draw>(entry.batches.size());
            var matrix = RenderSystem.getModelViewStack();
            matrix.pushMatrix().mul(item.pose().pose());
            try {
                int color = item.tintLayers().length == 0 ? -1 : item.tintLayers()[0];
                for (var batch : entry.batches) {
                    drawTint = batch.part.coating ? new Vector4f(((color>>>16)&255)/255f,
                            ((color>>>8)&255)/255f,(color&255)/255f,1) : null;
                    RenderSystem.getSequentialBuffer(batch.part.renderType.primitiveTopology()).getBuffer(batch.indices);
                    draws.add(new Draw(batch,batch.part.renderType.prepare()));
                }
            } finally {
                drawTint = null;
                matrix.popMatrix();
            }
            return draws;
        } catch (RuntimeException error) {
            failed(error);
            return null;
        }
    }

    // Nearby light samples share the same full-detail mesh. Fold smooth samples onto
    // the lightmap grid before the lookup so walking does not generate sub-level variants.
    private static int lightCell(int light) {
        int block = Math.min(15, ((light & 255) + 8) / 16);
        int sky = Math.min(15, (((light >>> 16) & 255) + 8) / 16);
        return net.minecraft.util.LightCoordsUtil.pack(block, sky);
    }

    private static Entry nearest(Key key, int tolerance) {
        Key best = null;
        int distance = Integer.MAX_VALUE;
        for (var other : ENTRIES.keySet()) {
            if (other.geometry != key.geometry || !other.format.equals(key.format) || other.overlay != key.overlay) continue;
            int block = Math.abs((other.light & 255) - (key.light & 255));
            int sky = Math.abs((other.light >>> 16) - (key.light >>> 16));
            int difference = Math.max(block,sky);
            if (difference <= tolerance && difference < distance) {
                distance = difference;
                best = other;
            }
        }
        return best == null ? null : ENTRIES.get(best);
    }

    private static boolean isImportedLensTexture(String path) {
        return switch (path) {
            case "item/nikon_z14_24", "item/nikon_z24_120", "item/nikon_z100_400", "item/nikon_z600_tc" -> true;
            default -> false;
        };
    }

    public static void failed(RuntimeException error) {
        if (!unavailable) {
            unavailable = true;
            LoggerFactory.getLogger("physical_camera").warn("HD item buffers unavailable. Using the normal item renderer.",error);
        }
    }

    static void trim() {
        if (!RenderSystem.isOnRenderThread() || ENTRIES.isEmpty()) return;
        evict(0,System.nanoTime()-10_000_000_000L);
    }

    private static boolean makeRoom(long bytes, long now, long limit) {
        if (bytes > limit) return false;
        evict(limit-bytes,now-IDLE_NANOS);
        return size+bytes <= limit;
    }

    private static void evict(long target, long cutoff) {
        var entries = ENTRIES.values().iterator();
        while (size > target && entries.hasNext()) {
            var entry = entries.next();
            if (entry.lastUsed > cutoff) continue;
            entries.remove();
            size -= entry.bytes;
            entry.close();
        }
    }

    private static Entry upload(Key key, long now) {
        var sections = new LinkedHashMap<Part,List<BakedQuad>>();
        for (var quad : key.geometry) {
            var material = quad.materialInfo();
            var part = new Part(material.itemRenderType(),material.isTinted());
            sections.computeIfAbsent(part,ignored -> new ArrayList<>()).add(quad);
        }
        var batches = new ArrayList<Batch>(sections.size());
        long bytes = 0;
        try {
            var attributes = new QuadInstance();
            attributes.setColor(-1);
            attributes.setLightCoords(key.light);
            attributes.setOverlayCoords(key.overlay);
            var local = new PoseStack().last();
            for (var section : sections.entrySet()) {
                Part part = section.getKey();
                var type = part.renderType;
                var format = type.format();
                int capacity = Math.multiplyExact(section.getValue().size()*4,format.getVertexSize());
                try (var storage = ByteBufferBuilder.exactlySized(capacity)) {
                    var builder = new BufferBuilder(storage,type.primitiveTopology(),format);
                    for (var quad : section.getValue()) builder.putBakedQuad(local,quad,attributes);
                    try (var result = builder.buildOrThrow()) {
                        var buffer = RenderSystem.getDevice().createBuffer(() -> "Dream Studio HD item",
                                GpuBuffer.USAGE_VERTEX,result.vertexBuffer());
                        batches.add(new Batch(part,buffer,result.drawState().indexCount()));
                        bytes += capacity;
                    }
                }
            }
        } catch (RuntimeException error) {
            batches.forEach(batch -> batch.vertices.close());
            throw error;
        }
        return new Entry(batches,bytes,now);
    }

    public static void close() {
        ENTRIES.values().forEach(Entry::close);
        ENTRIES.clear();
        size = 0;
        models = null;
        unavailable = false;
    }
}
