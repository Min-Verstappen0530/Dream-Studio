package dev.physicalcamera.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.physicalcamera.CameraPlayerRig;
import dev.physicalcamera.CameraHoldingState;
import dev.physicalcamera.PlayerCameraPose;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
abstract class AvatarCameraRendererMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("RETURN"))
    private void physicalCamera$extract(Avatar avatar, AvatarRenderState state, float partialTick, CallbackInfo info) {
        var holding = avatar instanceof Player player ? PlayerCameraPose.held(player,partialTick) : null;
        ((CameraHoldingState)(Object)state).physicalCamera$hold(holding);
    }

    @Inject(method = "renderHand", at = @At("HEAD"))
    private void physicalCamera$restoreFirstPersonArm(PoseStack pose, SubmitNodeCollector collector, int light,
                                                       Identifier skin, ModelPart arm, boolean sleeve, CallbackInfo info) {
        if (!arm.hasChild(CameraPlayerRig.ARM)) return;
        var model = ((AvatarRenderer<?>)(Object)this).getModel();
        CameraPlayerRig.reset(arm,arm == model.rightArm ? model.rightSleeve : model.leftSleeve);
    }
}
