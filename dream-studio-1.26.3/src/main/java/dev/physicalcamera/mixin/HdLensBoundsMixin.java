package dev.physicalcamera.mixin;

import dev.physicalcamera.HdLensMesh;
import java.util.function.Supplier;
import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(CuboidItemModelWrapper.class)
abstract class HdLensBoundsMixin implements HdLensMesh.Target {
    @Unique private HdLensMesh physicalCamera$mesh;

    @Override public void physicalCamera$attach(HdLensMesh mesh) {
        physicalCamera$mesh = mesh;
    }

    @ModifyArg(method = "update", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/renderer/item/ItemStackRenderState$LayerRenderState;setExtents(Ljava/util/function/Supplier;)V"))
    private Supplier<Vector3fc[]> physicalCamera$bounds(Supplier<Vector3fc[]> original) {
        return physicalCamera$mesh == null ? original : () -> physicalCamera$mesh.layer().bounds();
    }

    @ModifyArg(method = "update", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/renderer/item/ItemStackRenderState$LayerRenderState;setQuads(Lnet/minecraft/client/resources/model/geometry/ItemQuads;)V"))
    private ItemQuads physicalCamera$geometry(ItemQuads original) {
        return physicalCamera$mesh == null ? original : physicalCamera$mesh.layer().quads();
    }
}
