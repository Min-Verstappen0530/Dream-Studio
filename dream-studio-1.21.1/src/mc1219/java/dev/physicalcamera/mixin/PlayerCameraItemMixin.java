package dev.physicalcamera.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.physicalcamera.CameraPlayerRig;
import dev.physicalcamera.Z8ZoomModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
abstract class PlayerCameraItemMixin {
    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;FF)V",
            at = @At("HEAD"), cancellable = true)
    private void physicalCamera$drawHeldCamera(PoseStack pose, SubmitNodeCollector buffers, int light, ArmedEntityRenderState state,
                                               float yaw, float pitch, CallbackInfo info) {
        var layer = (RenderLayer<?,?>)(Object)this;
        if (!(layer.getParentModel() instanceof CameraPlayerRig rig)) return;
        var frame = rig.physicalCamera$frame();
        if (frame == null) return;
        var held = frame.hold();

        pose.pushPose();
        pose.mulPose(frame.item());
        if (held.focal() > 0) {
            Z8ZoomModel.submit(pose,buffers,light,held.stack(),held.focal(),held.zoom());
        } else {
            var client = Minecraft.getInstance();
            var item = new net.minecraft.client.renderer.item.ItemStackRenderState();
            client.getItemModelResolver().updateForTopItem(item, held.stack(), ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, client.level, client.player, 0);
            item.submit(pose, buffers, light, OverlayTexture.NO_OVERLAY, state.outlineColor);
        }
        pose.popPose();
        info.cancel();
    }
}
