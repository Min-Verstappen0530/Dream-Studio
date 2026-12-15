package dev.physicalcamera.mixin;

import dev.physicalcamera.CameraPlayerRig;
import dev.physicalcamera.CameraHoldingState;
import dev.physicalcamera.PlayerCameraPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerModel.class)
abstract class PlayerCameraModelMixin implements CameraPlayerRig {
    @Unique private Frame physicalCamera$frame;

    @Override public Frame physicalCamera$frame() { return physicalCamera$frame; }

    @Inject(method = "createMesh", at = @At("RETURN"))
    private static void physicalCamera$bakeArms(CubeDeformation skin, boolean slim, CallbackInfoReturnable<MeshDefinition> info) {
        CameraPlayerRig.addArms(info.getReturnValue(),skin,slim);
    }

    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("RETURN"))
    private void physicalCamera$bendArms(AvatarRenderState state, CallbackInfo info) {
        var model = (PlayerModel)(Object)this;
        CameraPlayerRig.reset(model.rightArm,model.rightSleeve);
        CameraPlayerRig.reset(model.leftArm,model.leftSleeve);
        PlayerCameraPose.Hold hold = ((CameraHoldingState)(Object)state).physicalCamera$hold();
        physicalCamera$frame = CameraPlayerRig.pose(hold,model.rightArm,model.leftArm,
                model.rightSleeve,model.leftSleeve,model.body,
                (float)Math.toRadians(state.xRot),(float)Math.toRadians(state.yRot),
                state.walkAnimationPos,state.walkAnimationSpeed);
    }
}
