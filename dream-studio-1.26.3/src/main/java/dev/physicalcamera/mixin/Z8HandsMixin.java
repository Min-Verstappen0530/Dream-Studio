package dev.physicalcamera.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.physicalcamera.CameraClient;
import dev.physicalcamera.CameraEquipment;
import dev.physicalcamera.FirstPersonCameraArm;
import dev.physicalcamera.Z8Presentation;
import dev.physicalcamera.Z8ZoomModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.entity.player.PlayerModelType;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class Z8HandsMixin {
    @Inject(method = "submitArmWithItem", at = @At("HEAD"), cancellable = true, require = 0)
    private void physicalCamera$holdZ8(PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands,
                                       float partial, float pitch, InteractionHand hand, float swing, ItemStack stack,
                                       float equippedOffset, PoseStack pose, SubmitNodeCollector collector, int light,
                                       CallbackInfo callback) {
        if (Minecraft.getInstance().gui.screen() instanceof AbstractContainerScreen<?>
                && CameraEquipment.usesHdModel(stack)) {
            callback.cancel();
            return;
        }
        var avatar = player.avatarRenderState;
        if (avatar == null || avatar.isInvisible || hands.isScoping) return;
        boolean main = hand == InteractionHand.MAIN_HAND;
        boolean cameraInMain = hands.handRenderSelection.renderMainHand && CameraClient.focalOf(hands.mainHandItem) >= 0;
        boolean cameraInOff = hands.handRenderSelection.renderOffHand && CameraClient.focalOf(hands.offHandItem) >= 0;
        if (!cameraInMain && !cameraInOff) return;
        callback.cancel();
        if (main != cameraInMain) return;
        int focal = CameraClient.focalOf(stack);
        if (focal < 0) return;
        float height = main ? hands.mainHandHeight : hands.offHandHeight;
        float previous = main ? hands.oldMainHandHeight : hands.oldOffHandHeight;
        float equip = Math.clamp(previous + partial*(height-previous),0,1);
        float lift = CameraClient.z8Lift();
        double zoom = focal > 0 ? CameraClient.zoomFraction(focal) : 0;

        pose.pushPose();
        var restingPose = pose.last().pose();
        var steadyPose = RenderSystem.getModelViewMatrixCopy().invert();
        // Cancel walk bob and turning lag for the whole rig, with a blend during lowering.
        float stability = CameraClient.showZ8Monitor() ? 1 : Math.min(1,4*lift);
        var rigRoot = new Matrix4f(restingPose).lerp(steadyPose,stability);
        pose.setIdentity();
        pose.mulPose(rigRoot);
        var cameraPose = Z8Presentation.pose(lift,equip);
        pose.pushPose();
        pose.mulPose(cameraPose);
        pose.pushPose();
        pose.scale(Z8Presentation.SCALE,Z8Presentation.SCALE,Z8Presentation.SCALE);
        if (focal > 0 && Minecraft.getInstance().player != null) {
            Z8ZoomModel.submit(pose,collector,avatar.lightCoords,stack,focal,zoom);
        } else {
            var item = main ? hands.mainHandRenderState : hands.offHandRenderState;
            item.submit(pose,collector,avatar.lightCoords,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,0);
        }
        pose.popPose();
        pose.popPose();
        float release = CameraClient.z8Release();
        var material = RenderTypes.entityCutout(avatar.skin.body().texturePath());
        for (boolean right : new boolean[]{true,false}) {
            var mesh = FirstPersonCameraArm.mesh(right,avatar.skin.model()==PlayerModelType.SLIM,
                    right ? avatar.showRightSleeve : avatar.showLeftSleeve);
            var arm = FirstPersonCameraArm.pose(cameraPose,right,focal,zoom,lift,release);
            pose.pushPose();
            pose.mulPose(arm.upper());
            collector.submitModelPart(mesh.upper(),pose,material,avatar.lightCoords,
                    net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,null);
            pose.popPose();
            pose.pushPose();
            pose.mulPose(arm.forearm());
            collector.submitModelPart(mesh.forearm(),pose,material,avatar.lightCoords,
                    net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,null);
            pose.popPose();
        }
        pose.popPose();
    }
}
