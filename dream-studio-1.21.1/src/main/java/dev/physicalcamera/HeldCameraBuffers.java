package dev.physicalcamera;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.slf4j.LoggerFactory;

/** First-person camera geometry only. The atlas, transforms and lightmap belong to the game. */
public final class HeldCameraBuffers {
    private static final Map<BakedModel,Entry> CACHE = new IdentityHashMap<>();
    private static final long LIMIT = 384L * 1024 * 1024;
    private static final long IDLE = 10_000_000_000L;
    private static long bytes, nextTrim;
    private static boolean unavailable;
    private static final int[] SAVED_LIGHT = new int[4];

    private static final class Entry {
        final List<VertexBuffer> opaque = new ArrayList<>(), glass = new ArrayList<>(), coating = new ArrayList<>();
        long used, size;
        void close() {
            opaque.forEach(VertexBuffer::close);
            glass.forEach(VertexBuffer::close);
            coating.forEach(VertexBuffer::close);
        }
    }

    private HeldCameraBuffers() {}

    static void trim() {
        long now=System.nanoTime();
        if (now < nextTrim) return;
        nextTrim=now+500_000_000L;
        HdLensBakedModel.trim(now-IDLE);
        evict(now-IDLE,0);
    }

    private static void evict(long cutoff,long needed) {
        var iter=CACHE.values().iterator();
        while(iter.hasNext()) {
            var entry=iter.next();
            if(entry.used>=cutoff || (needed>0 && bytes+needed<=LIMIT)) continue;
            iter.remove();
            bytes-=entry.size;
            entry.close();
        }
    }

    public static boolean hasIcon(ItemStack stack) {
        return CameraEquipment.isBody(stack) || CameraEquipment.lensType(stack) != null;
    }

    static boolean deferHands() {
        if (CameraClient.hasZ8View()) return CameraClient.showZ8Monitor();
        var client=Minecraft.getInstance();
        var player=client.player;
        if(player==null || !client.options.getCameraType().isFirstPerson() || player.isSpectator() ||
                player.isInvisible() || player.isScoping() || client.options.hideGui || RemixCompatibility.active()) return false;
        if(player.isUsingItem() && CameraClient.focalOf(player.getUseItem())<0) return false;
        return CameraEquipment.isBody(player.getMainHandItem()) || CameraEquipment.isBody(player.getOffhandItem())
                || CameraEquipment.isHdLens(player.getMainHandItem()) || CameraEquipment.isHdLens(player.getOffhandItem());
    }

    // Only the shadow map uses the matching standard kit. Z8ZoomModel keeps its focal length and travel.
    // Never replace geometry in the colour pass, including the player's third-person view.
    private static final ItemStack BODY_SHADOW=new ItemStack(CameraEquipment.body);
    public static ItemStack shadowStack(ItemStack held) {
        if (CameraEquipment.usesHdModel(held) && IrisCompatibility.SHADOW_PASS.getAsBoolean()) return BODY_SHADOW;
        return held;
    }
    public static boolean draw(ItemStack stack,ItemDisplayContext context,boolean left,PoseStack pose,int light,
                               int overlay,BakedModel model) {
        if (unavailable || left || context!=ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                || overlay!=OverlayTexture.NO_OVERLAY
                || !(CameraEquipment.isBody(stack) || CameraEquipment.isHdLens(stack))
                || stack.hasFoil() || RemixCompatibility.active() || CameraClient.capturingWorldFrame()
                || !RenderSystem.isOnRenderThread()) return false;
        if(!CameraClient.drawingDeferredHands() && IrisCompatibility.packState()!=IrisCompatibility.PackState.INACTIVE)
            return false;
        // Restrict unwrapping to the known static camera model in the hand pass.
        if (model instanceof net.fabricmc.fabric.api.renderer.v1.model.WrapperBakedModel)
            model=net.fabricmc.fabric.api.renderer.v1.model.WrapperBakedModel.unwrap(model);
        if(!(model instanceof SimpleBakedModel)) return false;
        try {
            var entry=CACHE.get(model);
            if(entry==null) {
                entry=upload(model);
                if(entry==null) return false;
                CACHE.put(model,entry);
                bytes+=entry.size;
            }
            entry.used=System.nanoTime();
            var transform=new Matrix4f(RenderSystem.getModelViewMatrix()).mul(pose.last().pose());
            drawLayer(entry.opaque,RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS),transform,light,0xffffff);
            if(!entry.glass.isEmpty() || !entry.coating.isEmpty()) {
                var glass=RenderType.entityTranslucentCull(TextureAtlas.LOCATION_BLOCKS);
                drawLayer(entry.glass,glass,transform,light,0xffffff);
                pose.pushPose();
                try {
                    applyModel(model,pose);
                    drawLayer(entry.coating,glass,transform,light,HdGlassCoating.tint(pose.last().pose(),light));
                } finally { pose.popPose(); }
            }
            return true;
        } catch(RuntimeException error) {
            unavailable=true;
            LoggerFactory.getLogger("physical_camera").warn("Using standard camera item rendering",error);
            return false;
        }
    }

    private static void applyModel(BakedModel model, PoseStack pose) {
        model.getTransforms().getTransform(ItemDisplayContext.FIRST_PERSON_RIGHT_HAND).apply(false,pose);
        pose.translate(-.5,-.5,-.5);
    }

    private static Entry upload(BakedModel model) {
        var random=RandomSource.create(42);
        var solid=model.getQuads(null,null,random);
        if(solid.size()<4096) return null;
        for(var side:Direction.values()) if(!model.getQuads(null,side,random).isEmpty()) return null;
        var glass=model instanceof HdLensBakedModel hd ? hd.glass() : List.<BakedQuad>of();
        // Only the lens coating carries a dynamic tint. Other tinted materials use the normal item renderer.
        for(var face:solid) if(face.isTinted()) return null;
        var entry=new Entry();
        entry.size=(solid.size()+glass.size())*4L*com.mojang.blaze3d.vertex.DefaultVertexFormat.NEW_ENTITY.getVertexSize();
        evict(System.nanoTime()-250_000_000L,entry.size);
        if(bytes+entry.size>LIMIT) return null;
        var pose=new PoseStack();
        applyModel(model,pose);
        try {
            HeldVertexUpload.upload(entry.opaque,solid,pose.last(),false);
            if(!glass.isEmpty()) {
                HeldVertexUpload.upload(entry.glass,glass,pose.last(),false);
                HeldVertexUpload.upload(entry.coating,glass,pose.last(),true);
            }
            LoggerFactory.getLogger("physical_camera").info("Cached hand geometry: {} solid, {} glass faces",solid.size(),glass.size());
            return entry;
        } catch(RuntimeException | Error error) {
            entry.close();
            throw error;
        } finally { VertexBuffer.unbind(); }
    }

    private static void drawLayer(List<VertexBuffer> buffers,RenderType type,Matrix4f transform,int light,int tint) {
        if(buffers.isEmpty()) return;
        var colour=RenderSystem.getShaderColor();
        float r=colour[0],g=colour[1],b=colour[2],a=colour[3];
        type.setupRenderState();
        try {
            var shader=RenderSystem.getShader();
            if(shader==null) throw new IllegalStateException("Missing item shader");
            RenderSystem.setShaderColor(r*((tint>>>16)&255)/255f,g*((tint>>>8)&255)/255f,b*(tint&255)/255f,a);
            // UV2 is constant for the whole item. Update it on our VAOs without re-uploading the geometry.
            int uv=GL20.glGetAttribLocation(shader.getId(),"UV2");
            if(uv>=0) GL30.glGetVertexAttribIiv(uv,GL20.GL_CURRENT_VERTEX_ATTRIB,SAVED_LIGHT);
            try {
                for(var buffer:buffers) {
                    buffer.bind();
                    if(uv>=0) {
                        GL20.glDisableVertexAttribArray(uv);
                        GL30.glVertexAttribI2i(uv,light&65535,light>>>16);
                    }
                    try { buffer.drawWithShader(transform,RenderSystem.getProjectionMatrix(),shader); }
                    finally { if(uv>=0) GL20.glEnableVertexAttribArray(uv); }
                }
            } finally {
                if(uv>=0) GL30.glVertexAttribI4i(uv,SAVED_LIGHT[0],SAVED_LIGHT[1],SAVED_LIGHT[2],SAVED_LIGHT[3]);
                VertexBuffer.unbind();
            }
        } finally {
            RenderSystem.setShaderColor(r,g,b,a);
            type.clearRenderState();
        }
    }
}
