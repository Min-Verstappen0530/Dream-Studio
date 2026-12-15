package dev.physicalcamera.mixin;

import dev.physicalcamera.CameraClient;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntityRenderer.class)
abstract class DroppedCameraLightMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;F)V",
            at = @At("TAIL"))
    private void physicalCamera$captureEquipment(ItemEntity entity, ItemEntityRenderState state, float partialTick, CallbackInfo callback) {
        if (CameraClient.isCameraEquipment(entity.getItem())) {
            int light = state.lightCoords;
            state.lightCoords = LightTexture.pack(Math.max(8, LightTexture.block(light)), LightTexture.sky(light));
        }
    }
}
