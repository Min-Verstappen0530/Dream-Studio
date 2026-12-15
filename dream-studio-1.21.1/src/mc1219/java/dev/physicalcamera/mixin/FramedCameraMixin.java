package dev.physicalcamera.mixin;

import dev.physicalcamera.CameraClient;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.entity.ItemFrameRenderer;
import net.minecraft.client.renderer.entity.state.ItemFrameRenderState;
import net.minecraft.world.entity.decoration.ItemFrame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemFrameRenderer.class)
abstract class FramedCameraMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/decoration/ItemFrame;Lnet/minecraft/client/renderer/entity/state/ItemFrameRenderState;F)V",
            at = @At("TAIL"))
    private void physicalCamera$captureEquipment(ItemFrame entity, ItemFrameRenderState state, float partialTick, CallbackInfo callback) {
        if (CameraClient.isCameraEquipment(entity.getItem())) {
            int light = state.lightCoords;
            state.lightCoords = LightTexture.pack(Math.max(8, LightTexture.block(light)), LightTexture.sky(light));
        }
    }
}
