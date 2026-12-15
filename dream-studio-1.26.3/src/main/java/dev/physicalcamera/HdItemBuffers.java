package dev.physicalcamera;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.vertex.VertexFormat;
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

    private record Key(List<BakedQuad> geometry, VertexFormat format, int light, int overlay, boolean staged) {
        @Override public int hashCode() {
            return 31*System.identityHashCode(geometry)+31*format.hashCode()+light+31*overlay;
        }
        @Override public boolean equals(Object other) {
            return other instanceof Key key && key.geometry == geometry && key.format.equals(format)
                    && key.staged == staged && key.light == light && key.overlay == overlay;
        }
    }

    private record Part(RenderType renderType, boolean coating) {
        boolean matches(BakedQuad quad) {
            var material = quad.materialInfo();
            return coating == material.isTinted() && renderType.equals(material.itemRenderType());
        }
    }
    private record Batch(Part part, GpuBuffer vertices, int indices, StagedVertexBuffer owner,
                         StagedVertexBuffer.Draw draw) {
        void requestIndices() {
            if (owner != null) owner.requestIndexCount(draw);
            else RenderSystem.getSequentialBuffer(part.renderType.primitiveTopology()).requestIndexCount(indices);
        }

        StagedVertexBuffer.ExecuteInfo geometry() {
            if (owner != null) return owner.getExecuteInfo(draw);
            var topology = part.renderType.primitiveTopology();
            var shared = RenderSystem.getSequentialBuffer(topology);
            return new StagedVertexBuffer.ExecuteInfo(vertices,null,shared.type(),0,0,indices,topology);
        }
    }
    private static final class Entry {
        final List<Batch> batches;
        final long bytes;
        long lastUsed;
        Entry(List<Batch> batches, long bytes, long lastUsed) {
            this.batches = batches;
            this.bytes = bytes;
            this.lastUsed = lastUsed;
        }
        void close() {
            if (!batches.isEmpty() && batches.getFirst().owner != null) {
                batches.getFirst().owner.close();
            } else {
                batches.forEach(batch -> batch.vertices.close());
            }
        }
    }

    public record Draw(Batch batch, PreparedRenderType renderType) {
        public void execute(com.mojang.renderpearl.api.commands.RenderPass pass, net.minecraft.client.renderer.oit.OitStage stage) {
            var geometry = batch.geometry();
            if (geometry == null) return;
            if (stage == null) renderType.drawFromBuffer(geometry,pass);
            else renderType.drawFromBufferOit(geometry,stage,pass);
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
        // Outside an active Iris pass never issue the custom persistent-buffer draw.
        // Minecraft builds and binds both buffers for this path, including all index offsets.
        var state = IrisCompatibility.packState();
        if (state == IrisCompatibility.PackState.UNKNOWN) return null;
        boolean staged = state == IrisCompatibility.PackState.INACTIVE;
        if (staged && !item.displayContext().firstPerson()) return null;
        var renderType = item.quads().getFirst().materialInfo().itemRenderType();
        var current = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
        if (models != current) {
            close();
            models = current;
        }
        if (unavailable) return null;
        try {
            var format = renderType.format();
            var key = new Key(item.quads(),format,lightCell(item.lightCoords()),item.overlayCoords(),staged);
            long now = System.nanoTime();
            var entry = ENTRIES.get(key);
            if (entry == null) entry = nearest(key,16);
            if (entry == null) {
                // Reserve for the staging storage as well as the vertex upload on the vanilla path.
                long estimate = (long)item.quads().size()*4*format.getVertexSize()*(staged ? 2 : 1);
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
                Part lastPart = null;
                PreparedRenderType prepared = null;
                for (var batch : entry.batches) {
                    batch.requestIndices();
                    if (lastPart != batch.part) {
                        lastPart = batch.part;
                        drawTint = lastPart.coating ? new Vector4f(((color>>>16)&255)/255f,
                                ((color>>>8)&255)/255f,(color&255)/255f,1) : null;
                        prepared = lastPart.renderType.prepare();
                    }
                    draws.add(new Draw(batch,prepared));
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
            if (other.staged != key.staged || other.geometry != key.geometry || !other.format.equals(key.format) || other.overlay != key.overlay) continue;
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
        // HD items have only a few materials. Count each group in first-seen order
        // instead of allocating a key and storing another reference for every face.
        var sections = new ArrayList<Part>(3);
        var counts = new int[4];
        for (var quad : key.geometry) {
            int i = 0;
            while (i < sections.size() && !sections.get(i).matches(quad)) i++;
            if (i == sections.size()) {
                var material = quad.materialInfo();
                sections.add(new Part(material.itemRenderType(),material.isTinted()));
                if (i == counts.length) counts = java.util.Arrays.copyOf(counts,i*2);
            }
            counts[i]++;
        }
        if (key.staged) return stageHands(key,now,sections,counts);
        var batches = new ArrayList<Batch>(sections.size());
        long bytes = 0;
        try {
            var attributes = new QuadInstance();
            attributes.setColor(-1);
            attributes.setLightCoords(key.light);
            attributes.setOverlayCoords(key.overlay);
            var local = new PoseStack().last();
            for (int i = 0; i < sections.size(); i++) {
                Part part = sections.get(i);
                var type = part.renderType;
                var format = type.format();
                int capacity = Math.multiplyExact(counts[i]*4,format.getVertexSize());
                try (var storage = ByteBufferBuilder.exactlySized(capacity)) {
                    var builder = new BufferBuilder(storage,type.primitiveTopology(),format);
                    for (var quad : key.geometry) {
                        if (sections.size() == 1 || part.matches(quad)) builder.putBakedQuad(local,quad,attributes);
                    }
                    try (var result = builder.buildOrThrow()) {
                        var buffer = RenderSystem.getDevice().createBuffer(() -> "Dream Studio HD item",
                                GpuBuffer.USAGE_VERTEX,result.vertexBuffer());
                        batches.add(new Batch(part,buffer,result.drawState().indexCount(),null,null));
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

    // Give each group its own draw, with at most 32,768 vertices per index range.
    // The staged buffer belongs to the entry for its entire lifetime. No raw offsets or
    // GPU buffers obtained from a previous render pass are reused.
    private static Entry stageHands(Key key,long now,List<Part> sections,int[] counts) {
        final int facesPerDraw = 8192;
        var batches = new ArrayList<Batch>();
        int bytes = 0;
        for (int i = 0; i < sections.size(); i++) {
            var type = sections.get(i).renderType;
            bytes = Math.addExact(bytes,Math.multiplyExact(counts[i]*4,type.format().getVertexSize()));
        }
        var staging = new StagedVertexBuffer(() -> "Dream Studio held model",bytes);
        try {
            var local = new PoseStack().last();
            var attributes = new QuadInstance();
            attributes.setColor(-1);
            attributes.setLightCoords(key.light);
            attributes.setOverlayCoords(key.overlay);
            for (var part : sections) {
                var type = part.renderType;
                com.mojang.blaze3d.vertex.VertexConsumer writer = null;
                int remaining = 0;
                for (var quad : key.geometry) {
                    if (sections.size() > 1 && !part.matches(quad)) continue;
                    if (remaining == 0) {
                        var draw = staging.appendDraw(type.format(),type.primitiveTopology());
                        writer = staging.getVertexBuilder(draw);
                        batches.add(new Batch(part,null,0,staging,draw));
                        remaining = facesPerDraw;
                    }
                    writer.putBakedQuad(local,quad,attributes);
                    remaining--;
                }
            }
            staging.upload();
            for (var batch : batches) {
                if (batch.draw.isEmpty()) throw new IllegalStateException("Empty staged camera draw");
            }
            return new Entry(batches,2L*bytes,now);
        } catch (RuntimeException | Error error) {
            staging.close();
            throw error;
        }
    }

    public static void close() {
        ENTRIES.values().forEach(Entry::close);
        ENTRIES.clear();
        size = 0;
        models = null;
        unavailable = false;
    }
}
