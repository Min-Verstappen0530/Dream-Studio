package dev.physicalcamera.mixin;

import dev.physicalcamera.CameraMath;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.physicalcamera.CameraClient;
import dev.physicalcamera.CameraEquipment;
import dev.physicalcamera.FirstPersonCameraArm;
import dev.physicalcamera.CameraRender1211;
import dev.physicalcamera.Z8Presentation;
import dev.physicalcamera.Z8ZoomModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ItemInHandRenderer.class, priority = 1500)
abstract class Z8HandsMixin {
    @Shadow private float mainHandHeight;
    @Shadow private float oMainHandHeight;
    @Shadow private float offHandHeight;
    @Shadow private float oOffHandHeight;
    @Shadow public abstract void renderItem(net.minecraft.world.entity.LivingEntity entity, ItemStack item,
            ItemDisplayContext context, boolean leftHand, PoseStack pose, MultiBufferSource buffers, int light);

    @Inject(method = "renderHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void physicalCamera$excludeHands(float delta, PoseStack pose, MultiBufferSource.BufferSource buffers,
                                             LocalPlayer player, int light, CallbackInfo ci) {
        if (!CameraClient.drawingDeferredHands()) {
            if (CameraRender1211.deferMonitorHands()) ci.cancel();
            return;
        }
        // The original hand pass can be intercepted by first-person body and animation mods.
        // Submit the rig once, inside the existing post-composite hand pass.
        var stack = player.getMainHandItem();
        int focal = CameraClient.focalOf(stack);
        boolean main = focal >= 0;
        if (!main) {
            stack = player.getOffhandItem();
            focal = CameraClient.focalOf(stack);
        }
        if (focal < 0 || player.isInvisible() || player.isScoping()) return;
        ci.cancel();
        if (Minecraft.getInstance().screen instanceof AbstractContainerScreen<?> && CameraEquipment.usesHdModel(stack)) return;
        float equip = main ? net.minecraft.util.Mth.lerp(delta,oMainHandHeight,mainHandHeight)
                           : net.minecraft.util.Mth.lerp(delta,oOffHandHeight,offHandHeight);
        physicalCamera$drawRig(player,stack,focal,1-equip,pose,buffers,light);
        buffers.endBatch();
    }

    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void physicalCamera$holdZ8(AbstractClientPlayer player, float delta, float pitch, InteractionHand hand,
                                      float swing, ItemStack stack, float equippedOffset, PoseStack pose,
                                      MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (Minecraft.getInstance().screen instanceof AbstractContainerScreen<?> && CameraEquipment.usesHdModel(stack)) {
            ci.cancel();
            return;
        }
        if (player.isInvisible() || player.isScoping()) return;
        if (player.isUsingItem() && CameraClient.focalOf(player.getUseItem()) < 0) return;
        boolean cameraInMain = CameraClient.focalOf(player.getMainHandItem()) >= 0;
        if (!cameraInMain && CameraClient.focalOf(player.getOffhandItem()) < 0) return;
        ci.cancel();
        if (CameraClient.capturingWorldFrame() || CameraClient.hasZ8View() && !CameraClient.showZ8Monitor()) return;
        if ((hand == InteractionHand.MAIN_HAND) != cameraInMain) return;
        int focal = CameraClient.focalOf(stack);
        if (focal < 0) return;

        physicalCamera$drawRig(player,stack,focal,equippedOffset,pose,buffers,light);
    }

    @org.spongepowered.asm.mixin.Unique
    private void physicalCamera$drawRig(AbstractClientPlayer player, ItemStack stack, int focal, float equippedOffset,
                                         PoseStack pose, MultiBufferSource buffers, int light) {
        float lift = CameraClient.z8Lift();
        double zoom = focal > 0 ? CameraClient.zoomFraction(focal) : 0;
        pose.pushPose();
        var restingPose = pose.last().pose();
        var steadyPose = new Matrix4f(RenderSystem.getModelViewMatrix()).invert();
        // Cancel walk bob and turning lag for the whole rig, with a blend during lowering.
        float stability = CameraClient.showZ8Monitor() ? 1 : Math.min(1,4*lift);
        var rigRoot = new Matrix4f(restingPose).lerp(steadyPose,stability);
        pose.setIdentity();
        pose.mulPose(rigRoot);
        var cameraPose = Z8Presentation.pose(lift,CameraMath.clamp(1-equippedOffset,0,1));
        pose.pushPose();
        pose.mulPose(cameraPose);
        pose.pushPose();
        pose.scale(Z8Presentation.SCALE,Z8Presentation.SCALE,Z8Presentation.SCALE);
        if (focal > 0) {
            Z8ZoomModel.submit(pose,buffers,light,stack,focal,zoom);
        } else {
            renderItem(player,stack,ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,false,pose,buffers,light);
        }
        pose.popPose();
        pose.popPose();
        float release = CameraClient.z8Release();
        var skin = player.getSkin();
        var material = buffers.getBuffer(RenderType.entityCutoutNoCull(skin.texture()));
        for (boolean right : new boolean[]{true,false}) {
            var mesh = FirstPersonCameraArm.mesh(right,skin.model()==PlayerSkin.Model.SLIM,
                    player.isModelPartShown(right ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE));
            var arm = FirstPersonCameraArm.pose(cameraPose,right,focal,zoom,lift,release);
            pose.pushPose();
            pose.mulPose(arm.upper());
            mesh.upper().render(pose,material,light,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
            pose.popPose();
            pose.pushPose();
            pose.mulPose(arm.forearm());
            mesh.forearm().render(pose,material,light,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
        pose.popPose();
    }
}
