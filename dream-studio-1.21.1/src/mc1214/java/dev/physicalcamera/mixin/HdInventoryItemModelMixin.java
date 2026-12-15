package dev.physicalcamera.mixin;

import dev.physicalcamera.HdLensBakedModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.item.BlockModelWrapper;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockModelWrapper.class)
abstract class HdInventoryItemModelMixin {
    @Shadow @Final private BakedModel model;

    @Inject(method = "update", at = @At("HEAD"), cancellable = true)
    private void physicalCamera$inventoryItem(ItemStackRenderState state, ItemStack stack,
            ItemModelResolver resolver, ItemDisplayContext context, ClientLevel level,
            LivingEntity entity, int seed, CallbackInfo callback) {
        if (!(model instanceof HdLensBakedModel lens)) return;
        if (HdLensBakedModel.inventoryPortrait()) {
            callback.cancel();
        } else if (context == ItemDisplayContext.GUI && lens.guiModel() != lens) {
            state.newLayer().setupBlockModel(lens.guiModel(), ItemBlockRenderTypes.getRenderType(stack));
            callback.cancel();
        }
    }
}
