package dev.physicalcamera.mixin;

import dev.physicalcamera.CameraRenderState;
import dev.physicalcamera.PlayerCameraPose;
import net.minecraft.client.renderer.entity.state.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(PlayerRenderState.class)
abstract class PlayerCameraStateMixin implements CameraRenderState {
    @Unique private PlayerCameraPose.Hold physicalCamera$heldCamera;

    @Override public PlayerCameraPose.Hold physicalCamera$hold() { return physicalCamera$heldCamera; }
    @Override public void physicalCamera$hold(PlayerCameraPose.Hold value) { physicalCamera$heldCamera = value; }
}
