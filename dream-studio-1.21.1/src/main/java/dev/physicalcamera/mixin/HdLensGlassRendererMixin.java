package dev.physicalcamera.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.physicalcamera.HdLensBakedModel;
import dev.physicalcamera.HdGlassCoating;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemRenderer.class)
abstract class HdLensGlassRendererMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void physicalCamera$omitPortraitItems(ItemStack stack, ItemDisplayContext context, boolean leftHand,
            PoseStack pose, MultiBufferSource buffers, int light, int overlay, BakedModel model, CallbackInfo callback) {
        if (model instanceof HdLensBakedModel && HdLensBakedModel.inventoryPortrait() && dev.physicalcamera.CameraEquipment.usesHdModel(stack)
                || dev.physicalcamera.HeldCameraBuffers.draw(stack,context,leftHand,pose,light,overlay,model)) callback.cancel();
    }

    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true)
    private BakedModel physicalCamera$inventoryIcon(BakedModel original, ItemStack stack, ItemDisplayContext context) {
        // Continuity can wrap even non-emissive camera models. Recover only our own geometry.
        if (!(original instanceof HdLensBakedModel)
                && (!(original instanceof net.fabricmc.fabric.api.renderer.v1.model.WrapperBakedModel)
                    || !dev.physicalcamera.HeldCameraBuffers.hasIcon(stack))) return original;
        var model = net.fabricmc.fabric.api.renderer.v1.model.WrapperBakedModel.unwrap(original);
        if (!(model instanceof HdLensBakedModel lens)) return original;
        return context == ItemDisplayContext.GUI ? lens.guiModel() : lens;
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/ItemRenderer;renderModelLists(Lnet/minecraft/client/resources/model/BakedModel;Lnet/minecraft/world/item/ItemStack;IILcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;)V",
            shift = At.Shift.AFTER))
    private void physicalCamera$renderGlass(ItemStack stack, ItemDisplayContext display, boolean leftHand,
                                           PoseStack pose, MultiBufferSource buffers, int light, int overlay,
                                           BakedModel model, CallbackInfo callback) {
        if (model instanceof HdLensBakedModel lens && !lens.glass().isEmpty()) {
            var layer = RenderType.entityTranslucentCull(TextureAtlas.LOCATION_BLOCKS);
            var vertices = buffers.getBuffer(layer);
            var matrix = pose.last();
            int tint = HdGlassCoating.tint(matrix.pose(),light);
            float red = ((tint>>>16)&255)/255f, green = ((tint>>>8)&255)/255f, blue = (tint&255)/255f;
            for (var quad : lens.glass()) {
                if (quad.isTinted()) vertices.putBulkData(matrix,quad,red,green,blue,1,light,overlay);
                else vertices.putBulkData(matrix,quad,1,1,1,1,light,overlay);
            }
        }
    }
}
