package dev.physicalcamera.mixin;

import dev.physicalcamera.CameraRenderState;
import dev.physicalcamera.PlayerCameraPose;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.player.Player;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
abstract class PlayerCameraRendererMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("RETURN"))
    private void physicalCamera$extractCamera(Avatar avatar, AvatarRenderState state, float time, CallbackInfo callback) {
        ((CameraRenderState) state).physicalCamera$hold(avatar instanceof Player player ? PlayerCameraPose.held(player, time) : null);
    }
}
