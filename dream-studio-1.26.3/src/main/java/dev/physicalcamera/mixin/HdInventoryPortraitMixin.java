package dev.physicalcamera.mixin;

import dev.physicalcamera.CameraEquipment;
import dev.physicalcamera.CameraHoldingState;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(InventoryScreen.class)
abstract class HdInventoryPortraitMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;",
            at = @At("RETURN"))
    private static void physicalCamera$omitHdHands(LivingEntity entity, CallbackInfoReturnable<EntityRenderState> result) {
        if (!(result.getReturnValue() instanceof AvatarRenderState avatar)) return;
        var rig = (CameraHoldingState)(Object)avatar;
        if (rig.physicalCamera$hold() != null && physicalCamera$isHd(rig.physicalCamera$hold().stack())) {
            rig.physicalCamera$hold(null);
        }
        if (physicalCamera$isHd(avatar.rightHandItemStack)) avatar.rightHandItemState.clear();
        if (physicalCamera$isHd(avatar.leftHandItemStack)) avatar.leftHandItemState.clear();
    }

    @Unique
    private static boolean physicalCamera$isHd(ItemStack stack) {
        return stack != null && CameraEquipment.usesHdModel(stack);
    }
}
