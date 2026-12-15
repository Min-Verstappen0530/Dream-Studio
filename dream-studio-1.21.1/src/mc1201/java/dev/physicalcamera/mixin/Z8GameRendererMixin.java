package dev.physicalcamera.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.physicalcamera.CameraClient;
import dev.physicalcamera.CameraRender1211;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
abstract class Z8GameRendererMixin {
    @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
    private void physicalCamera$steadyView(PoseStack pose,float partialTick,CallbackInfo info) {
        if (CameraClient.hasZ8View()) info.cancel();
    }

    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void physicalCamera$projection(Camera camera, float delta, boolean world, CallbackInfoReturnable<Double> ci) {
        ci.setReturnValue(CameraRender1211.fov(ci.getReturnValue(),world));
    }

    @Inject(method = "getProjectionMatrix", at = @At("RETURN"))
    private void physicalCamera$photoAspect(double fov, CallbackInfoReturnable<Matrix4f> ci) {
        CameraRender1211.photoAspect(ci.getReturnValue());
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void physicalCamera$poll(float tick, long frameTime, boolean renderWorld, CallbackInfo ci) {
        CameraRender1211.beginFrame();
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(FJLcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private void physicalCamera$render(GameRenderer renderer, float tick, long frameTime, PoseStack pose, Operation<Void> draw) {
        draw.call(renderer,tick,frameTime,pose);
        CameraRender1211.drawMonitorHands(tick);
        CameraRender1211.nativePhoto(() -> draw.call(renderer,tick,frameTime,new PoseStack()));
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/vertex/PoseStack;FJZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;)V",
            shift = At.Shift.AFTER))
    private void physicalCamera$world(float tick, long frameTime, PoseStack pose, CallbackInfo ci) {
        CameraRender1211.afterVanillaWorld();
    }

    @Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true)
    private void physicalCamera$cleanView(PoseStack pose, Camera camera, float delta, CallbackInfo ci) {
        if (CameraClient.capturingWorldFrame()
                || CameraClient.hasZ8View() && !CameraClient.showZ8Monitor()) ci.cancel();
    }
}
