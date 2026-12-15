package dev.physicalcamera.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.physicalcamera.CameraPlayerRig;
import dev.physicalcamera.Z8ZoomModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
abstract class PlayerCameraItemMixin {
    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;FF)V",
            at = @At("HEAD"), cancellable = true)
    private void physicalCamera$drawHeldCamera(PoseStack pose, SubmitNodeCollector collector, int light,
                                               ArmedEntityRenderState state, float yaw, float pitch, CallbackInfo info) {
        var layer = (RenderLayer<?,?>)(Object)this;
        if (!(layer.getParentModel() instanceof PlayerModel playerModel)) return;
        var frame = ((CameraPlayerRig)(Object)playerModel).physicalCamera$frame();
        if (frame == null) return;
        var held = frame.hold();

        pose.pushPose();
        playerModel.root().translateAndRotate(pose);
        pose.mulPose(frame.item());
        if (held.focal() > 0) {
            Z8ZoomModel.submit(pose,collector,light,held.stack(),held.focal(),held.zoom());
        } else {
            var item = new ItemStackRenderState();
            var client = Minecraft.getInstance();
            client.getItemModelResolver().updateForLiving(item,held.stack(),ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,client.player);
            item.submit(pose,collector,light,OverlayTexture.NO_OVERLAY,state.outlineColor);
        }
        pose.popPose();
        info.cancel();
    }
}
