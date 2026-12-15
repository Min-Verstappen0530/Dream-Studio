package dev.physicalcamera.mixin;

import dev.physicalcamera.CameraPlayerRig;
import dev.physicalcamera.PlayerCameraPose;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.world.entity.LivingEntity;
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

    @Override public void physicalCamera$pose(PlayerCameraPose.Hold hold, float pitch, float yaw, float stride, float walk) {
        var model = (PlayerModel<?>)(Object)this;
        physicalCamera$frame = CameraPlayerRig.pose(hold,model.rightArm,model.leftArm,
                model.rightSleeve,model.leftSleeve,model.body,pitch,yaw,stride,walk);
    }

    @Inject(method = "createMesh", at = @At("RETURN"))
    private static void physicalCamera$bakeArms(CubeDeformation skin, boolean slim, CallbackInfoReturnable<MeshDefinition> info) {
        CameraPlayerRig.addArms(info.getReturnValue(),skin,slim);
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("RETURN"))
    private void physicalCamera$reset(LivingEntity entity, float stride, float walk, float age, float yaw, float pitch, CallbackInfo info) {
        var model = (PlayerModel<?>)(Object)this;
        CameraPlayerRig.reset(model.rightArm,model.rightSleeve);
        CameraPlayerRig.reset(model.leftArm,model.leftSleeve);
        physicalCamera$frame = null;
    }
}
