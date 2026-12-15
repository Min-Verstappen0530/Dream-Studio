package dev.physicalcamera.mixin;

import java.util.List;
import java.util.function.Function;
import net.minecraft.client.color.item.ItemTintSource;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.item.BlockModelWrapper;
import net.minecraft.client.renderer.item.ModelRenderProperties;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(BlockModelWrapper.class)
public interface BlockModelWrapperAccess {
    @Invoker("<init>")
    static BlockModelWrapper physicalCamera$model(List<ItemTintSource> tints, List<BakedQuad> quads,
            ModelRenderProperties properties, Function<ItemStack, RenderType> renderType) {
        throw new AssertionError();
    }
}
