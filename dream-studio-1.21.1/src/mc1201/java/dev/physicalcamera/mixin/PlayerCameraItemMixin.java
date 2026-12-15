package dev.physicalcamera.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.physicalcamera.CameraPlayerRig;
import dev.physicalcamera.Z8ZoomModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
abstract class PlayerCameraItemMixin {
    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFFFFF)V",
            at = @At("HEAD"), cancellable = true)
    private void physicalCamera$drawHeldCamera(PoseStack pose, MultiBufferSource buffers, int light, LivingEntity entity,
                                               float stride, float walk, float partial, float age, float yaw, float pitch, CallbackInfo info) {
        var layer = (RenderLayer<?,?>)(Object)this;
        if (!(layer.getParentModel() instanceof CameraPlayerRig rig)) return;
        var frame = rig.physicalCamera$frame();
        if (frame == null) return;
        var held = frame.hold();
        var item = dev.physicalcamera.HeldCameraBuffers.shadowStack(held.stack());

        pose.pushPose();
        pose.mulPoseMatrix(frame.item());
        if (held.focal() > 0) {
            Z8ZoomModel.submit(pose,buffers,light,item,held.focal(),held.zoom());
        } else {
            Minecraft.getInstance().getItemRenderer().renderStatic(item,ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,
                    light,OverlayTexture.NO_OVERLAY,pose,buffers,entity.level(),entity.getId());
        }
        pose.popPose();
        info.cancel();
    }
}
