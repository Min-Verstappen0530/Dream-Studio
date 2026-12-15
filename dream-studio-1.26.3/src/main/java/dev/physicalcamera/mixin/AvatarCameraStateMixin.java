package dev.physicalcamera.mixin;

import dev.physicalcamera.CameraHoldingState;
import dev.physicalcamera.PlayerCameraPose;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(AvatarRenderState.class)
abstract class AvatarCameraStateMixin implements CameraHoldingState {
    @Unique private PlayerCameraPose.Hold physicalCamera$hold;

    @Override public PlayerCameraPose.Hold physicalCamera$hold() { return physicalCamera$hold; }
    @Override public void physicalCamera$hold(PlayerCameraPose.Hold hold) { physicalCamera$hold = hold; }
}
