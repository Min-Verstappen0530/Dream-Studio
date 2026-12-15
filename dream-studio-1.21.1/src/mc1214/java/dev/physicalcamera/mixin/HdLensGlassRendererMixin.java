package dev.physicalcamera.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.physicalcamera.HdGlassCoating;
import dev.physicalcamera.HdLensBakedModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemRenderer.class)
abstract class HdLensGlassRendererMixin {
    @Inject(method = "renderItem", at = @At("TAIL"))
    private static void physicalCamera$renderGlass(ItemDisplayContext display, PoseStack pose,
            MultiBufferSource buffers, int light, int overlay, int[] tints, BakedModel model,
            RenderType renderType, ItemStackRenderState.FoilType foil, CallbackInfo callback) {
        if (!(model instanceof HdLensBakedModel lens) || lens.glass().isEmpty()) return;
        var vertices = buffers.getBuffer(RenderType.itemEntityTranslucentCull(TextureAtlas.LOCATION_BLOCKS));
        var matrix = pose.last();
        int tint = HdGlassCoating.tint(matrix.pose(), light);
        float red = ((tint >>> 16) & 255) / 255f;
        float green = ((tint >>> 8) & 255) / 255f;
        float blue = (tint & 255) / 255f;
        for (var quad : lens.glass()) {
            if (quad.isTinted()) vertices.putBulkData(matrix, quad, red, green, blue, 1, light, overlay);
            else vertices.putBulkData(matrix, quad, 1, 1, 1, 1, light, overlay);
        }
    }
}
