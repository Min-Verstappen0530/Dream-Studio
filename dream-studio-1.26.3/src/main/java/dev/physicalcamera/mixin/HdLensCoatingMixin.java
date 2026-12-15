package dev.physicalcamera.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.physicalcamera.HdGlassCoating;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemStackRenderState.LayerRenderState.class)
abstract class HdLensCoatingMixin {
    @WrapOperation(method = "submit", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitItem(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;III[ILnet/minecraft/client/resources/model/geometry/ItemQuads;Lnet/minecraft/client/renderer/item/ItemStackRenderState$FoilType;)V"))
    private void physicalCamera$tintOptics(SubmitNodeCollector collector, PoseStack pose, ItemDisplayContext context,
            int light, int overlay, int outline, int[] tints, ItemQuads quads, ItemStackRenderState.FoilType foil,
            Operation<Void> draw) {
        if (tints.length == 1 && tints[0] == HdGlassCoating.TINT_MARKER) {
            tints[0] = HdGlassCoating.tint(pose.last().pose(),light);
        }
        draw.call(collector,pose,context,light,overlay,outline,tints,quads,foil);
    }
}
