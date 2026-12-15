package dev.physicalcamera;

import java.util.IdentityHashMap;
import java.util.Map;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.decoration.painting.Painting;
import net.minecraft.world.item.ItemStack;

final class WallPhotoRenderer extends PaintingRenderer {
    private record Cached(ItemStack source,PrinterPicture picture) {}
    private static final Map<WallPhoto,Cached> loaded=new IdentityHashMap<>();
    WallPhotoRenderer(EntityRendererProvider.Context ctx) { super(ctx); }
    static void register() {
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(PrinterNetwork.Print.TYPE,(msg,ctx)->{
            var world=ctx.client().level;
            if (world!=null && world.getEntity(msg.entity()) instanceof WallPhoto frame
                    && msg.id().equals(PrinterPhoto.printId(frame.contents()))) {
                var item=frame.contents();
                var cached=loaded.get(frame);
                var picture=cached==null ? new PrinterPicture("wall_photo/"+frame.getUUID()) : cached.picture;
                if (picture.load(msg.jpeg())) loaded.put(frame,new Cached(item,picture));
            }
        });
        EntityRendererRegistry.register(PhotoFrames.entityType,WallPhotoRenderer::new);
        ClientEntityEvents.ENTITY_UNLOAD.register((entity,world)->{
            if (entity instanceof WallPhoto frame) {
                var cached=loaded.remove(frame);
                if (cached!=null) cached.picture.clear();
            }
        });
    }
    private PrinterPicture picture(WallPhoto photo) {
        var source=photo.contents();
        var entry=loaded.get(photo);
        if (entry!=null && entry.source==source) return entry.picture;
        if (entry!=null) entry.picture.clear();
        var picture=new PrinterPicture("wall_photo/"+photo.getUUID());
        if (!source.isEmpty()) picture.load(PrinterPhoto.pixels(source));
        loaded.put(photo,new Cached(source,picture));
        return picture;
    }
    private static void draw(PoseStack.Pose pose,VertexConsumer buffer,PrinterPicture picture,float width,float height,int light) {
        // The rail grows by one texture pixel per size, with a one-pixel mat inside it.
        float margin=(width+1)/16f;
        float w=Math.min(width-2*margin,(height-2*margin)*picture.aspect())/2;
        float h=w/picture.aspect();
        vertex(pose,buffer,w,h,0,0,light);
        vertex(pose,buffer,w,-h,0,1,light);
        vertex(pose,buffer,-w,-h,1,1,light);
        vertex(pose,buffer,-w,h,1,0,light);
    }
    private static void vertex(PoseStack.Pose pose,VertexConsumer buffer,float x,float y,float u,float v,int light) {
        buffer.addVertex(pose,x,y,-.033f).setColor(-1).setUv(u,v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(pose,0,0,-1);
    }
    static final class State extends net.minecraft.client.renderer.entity.state.PaintingRenderState {
        PrinterPicture photo;
    }
    @Override public State createRenderState() { return new State(); }
    @Override public void extractRenderState(Painting entity,net.minecraft.client.renderer.entity.state.PaintingRenderState state,float tick) {
        super.extractRenderState(entity,state,tick);
        ((State)state).photo=picture((WallPhoto)entity);
    }
    @Override public void submit(net.minecraft.client.renderer.entity.state.PaintingRenderState state,PoseStack pose,
                                 SubmitNodeCollector nodes,net.minecraft.client.renderer.state.level.CameraRenderState camera) {
        super.submit(state,pose,nodes,camera);
        var picture=((State)state).photo;
        if (state.variant==null || picture==null || !picture.ready()) return;
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(180-90*state.direction.get2DDataValue()));
        int w=state.variant.width(),h=state.variant.height(),light=state.lightCoords;
        nodes.submitCustomGeometry(pose,net.minecraft.client.renderer.rendertype.RenderTypes.entitySolid(picture.texture()),
                (transform,buffer)->draw(transform,buffer,picture,w,h,light));
        pose.popPose();
    }
}
