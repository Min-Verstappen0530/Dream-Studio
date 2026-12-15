package dev.physicalcamera.mixin;

import dev.physicalcamera.CameraMath;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.physicalcamera.CameraPlayerRig;
import dev.physicalcamera.PlayerCameraPose;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntityRenderer.class)
abstract class PlayerCameraRendererMixin {
    @WrapOperation(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V"))
    @SuppressWarnings("rawtypes")
    private void physicalCamera$poseWorldPlayer(EntityModel model, Entity entity, float stride, float walk,
                                                float age, float yaw, float pitch, Operation<Void> original) {
        original.call(model,entity,stride,walk,age,yaw,pitch);
        if (model instanceof CameraPlayerRig rig && entity instanceof Player player) {
            var holding = PlayerCameraPose.held(player,CameraMath.clamp(age-player.tickCount,0,1));
            rig.physicalCamera$pose(holding,(float)Math.toRadians(pitch),(float)Math.toRadians(yaw),stride,walk);
        }
    }
}
