package dev.physicalcamera.mixin;

import dev.physicalcamera.CameraClient;
import dev.physicalcamera.CameraEquipmentRenderState;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntityRenderer.class)
abstract class DroppedCameraLightMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;F)V",
            at = @At("TAIL"))
    private void physicalCamera$captureEquipment(ItemEntity entity, ItemEntityRenderState state, float partialTick, CallbackInfo callback) {
        ((CameraEquipmentRenderState) state).dreamStudio$setCameraEquipment(CameraClient.isCameraEquipment(entity.getItem()));
    }

    @ModifyVariable(method = "render(Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"), argsOnly = true)
    private int physicalCamera$readableMaterial(int light, ItemEntityRenderState entity) {
        return ((CameraEquipmentRenderState) entity).dreamStudio$isCameraEquipment()
                ? LightTexture.pack(Math.max(8,LightTexture.block(light)),LightTexture.sky(light)) : light;
    }
}
