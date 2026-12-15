package dev.physicalcamera.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.platform.Transparency;
import dev.physicalcamera.HdLensMesh;
import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.resources.model.ResolvedModel;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.client.resources.model.sprite.TextureSlots;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CuboidItemModelWrapper.Unbaked.class)
abstract class HdLensGeometryMixin {
    @Inject(method = "bake", at = @At("RETURN"))
    private void physicalCamera$deferMesh(ItemModel.BakingContext context, Matrix4fc transform,
            CallbackInfoReturnable<ItemModel> result, @Local ResolvedModel model,
            @Local TextureSlots slots, @Local QuadCollection existing) {
        var texture = slots.getMaterial("dream_studio_hd_lens");
        if (texture == null || !texture.sprite().getNamespace().equals("physical_camera")) return;
        String path = texture.sprite().getPath();
        if (!HdLensMesh.isMeshTexture(path) || path.endsWith("_glass")
                || !(result.getReturnValue() instanceof HdLensMesh.Target target)) return;

        // Resolve atlas materials during reload; keep no reference to the baker or the resource manager.
        var materials = context.blockModelBaker().materials();
        var opaque = BakedQuad.MaterialInfo.of(materials.get(texture,model),Transparency.NONE,-1,false,0);
        BakedQuad.MaterialInfo glass = null, coating = null;
        var slot = slots.getMaterial("dream_studio_hd_glass");
        if (slot != null) {
            var baked = materials.get(slot,model);
            glass = BakedQuad.MaterialInfo.of(baked,Transparency.TRANSLUCENT,-1,false,0);
            coating = BakedQuad.MaterialInfo.of(baked,Transparency.TRANSLUCENT,0,false,0);
        }
        boolean mounted = slots.getMaterial("dream_studio_hd_mount") != null;
        int part = slots.getMaterial("dream_studio_hd_fixed") != null ? 0
                : slots.getMaterial("dream_studio_hd_front") != null ? 1
                : slots.getMaterial("dream_studio_hd_sleeve") != null ? 2
                : slots.getMaterial("dream_studio_hd_tc") != null ? -2 : -1;
        var base = path.equals("item/z8_hd") ? QuadCollection.EMPTY : existing;
        target.physicalCamera$attach(new HdLensMesh(path,mounted,part,base,opaque,glass,coating));
    }
}
