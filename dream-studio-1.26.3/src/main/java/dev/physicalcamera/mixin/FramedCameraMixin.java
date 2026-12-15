package dev.physicalcamera.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.physicalcamera.CameraClient;
import dev.physicalcamera.CameraEquipment;
import dev.physicalcamera.GroundEquipmentPass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ItemFrameRenderer;
import net.minecraft.client.renderer.entity.state.ItemFrameRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemFrameRenderer.class)
abstract class FramedCameraMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/decoration/ItemFrame;Lnet/minecraft/client/renderer/entity/state/ItemFrameRenderState;F)V",
            at = @At("RETURN"))
    private void physicalCamera$markFrame(ItemFrame frame, ItemFrameRenderState state, float partialTick, CallbackInfo callback) {
        var equipment = (GroundEquipmentPass.EquipmentState)state;
        equipment.physicalCamera$equipment(CameraClient.isCameraEquipment(frame.getItem()));
        equipment.physicalCamera$diffuseItem(CameraEquipment.isHdBody(frame.getItem())
                || CameraEquipment.usesImportedLens(frame.getItem()));
    }

    @WrapOperation(method = "submit(Lnet/minecraft/client/renderer/entity/state/ItemFrameRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"))
    private void physicalCamera$submit(ItemStackRenderState item, PoseStack pose, SubmitNodeCollector collector,
            int light, int overlay, int outline, Operation<Void> draw, ItemFrameRenderState frame,
            PoseStack framePose, SubmitNodeCollector frameCollector, CameraRenderState camera) {
        var equipment = (GroundEquipmentPass.EquipmentState)frame;
        if (equipment.physicalCamera$equipment()
                && outline == 0 && !CameraClient.renderingShadowPass()
                && physicalCamera$covered(item,pose.last().pose(),camera.pos)) return;
        if (equipment.physicalCamera$diffuseItem() && outline == 0) {
            var deferred = GroundEquipmentPass.deferredItems();
            if (deferred != null) collector = deferred;
        }
        draw.call(item,pose,collector,light,overlay,outline);
    }

    @Unique
    private static boolean physicalCamera$covered(ItemStackRenderState item, Matrix4fc transform, Vec3 eye) {
        var level = Minecraft.getInstance().level;
        if (level == null || eye == null || item.isEmpty()) return false;
        var center = eye.add(transform.m30(),transform.m31(),transform.m32());
        if (eye.distanceToSqr(center) > 64*64) return false;
        var hit = level.clip(new ClipContext(eye,center,ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,CollisionContext.empty()));
        if (hit.getType() != HitResult.Type.BLOCK || hit.isInside()) return false;
        var pos = hit.getBlockPos();
        if (!level.getBlockState(pos).isSolidRender()) return false;

        // One opaque cube has to cover the whole model. Partial overlaps use world depth.
        AABB blocker = new AABB(pos).deflate(.0002);
        AABB bounds = item.getModelBoundingBox().inflate(.001);
        var point = new Vector3f();
        for (int i = 0; i < 8; i++) {
            point.set((i&1) == 0 ? bounds.minX : bounds.maxX,(i&2) == 0 ? bounds.minY : bounds.maxY,
                    (i&4) == 0 ? bounds.minZ : bounds.maxZ).mulPosition(transform);
            if (blocker.clip(eye,eye.add(point.x,point.y,point.z)).isEmpty()) return false;
        }
        return true;
    }
}
