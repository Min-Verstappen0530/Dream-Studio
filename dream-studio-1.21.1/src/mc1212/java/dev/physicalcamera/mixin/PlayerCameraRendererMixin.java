package dev.physicalcamera.mixin;

import dev.physicalcamera.CameraRenderState;
import dev.physicalcamera.PlayerCameraPose;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.entity.state.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerRenderer.class)
abstract class PlayerCameraRendererMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/client/player/AbstractClientPlayer;Lnet/minecraft/client/renderer/entity/state/PlayerRenderState;F)V",
            at = @At("RETURN"))
    private void physicalCamera$extractCamera(AbstractClientPlayer player, PlayerRenderState state, float time, CallbackInfo callback) {
        ((CameraRenderState) state).physicalCamera$hold(PlayerCameraPose.held(player, time));
    }
}
