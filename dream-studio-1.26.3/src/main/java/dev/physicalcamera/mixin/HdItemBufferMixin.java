package dev.physicalcamera.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.physicalcamera.HdItemBuffers;
import java.util.IdentityHashMap;
import java.util.List;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer;
import net.minecraft.client.renderer.oit.OitStage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ItemFeatureRenderer.class)
abstract class HdItemBufferMixin extends RenderTypeFeatureRenderer<ItemFeatureRenderer.Submit> {
    @Unique private final IdentityHashMap<ItemFeatureRenderer.Submit,List<HdItemBuffers.Draw>> physicalCamera$buffered =
            new IdentityHashMap<>();

    @WrapMethod(method = "prepareMainSubmit")
    private void physicalCamera$prepare(ItemFeatureRenderer.Submit item, Operation<Void> original) {
        var draws = HdItemBuffers.prepare(item);
        if (draws == null) original.call(item);
        else physicalCamera$buffered.put(item,draws);
    }

    @Override public void executeGroup(FeatureFrameContext context, OitStage stage, RenderPass pass, int group,
            List<ItemFeatureRenderer.Submit> items, boolean translucent) {
        super.executeGroup(context,stage,pass,group,items,translucent);
        try {
            for (var item : items) {
                var draws = physicalCamera$buffered.get(item);
                if (draws != null) for (var draw : draws) draw.execute(pass,stage);
            }
        } catch (RuntimeException error) {
            physicalCamera$buffered.clear();
            HdItemBuffers.failed(error);
        }
    }

    @Override public void finishExecute(FeatureFrameContext context) {
        try {
            super.finishExecute(context);
        } finally {
            physicalCamera$buffered.clear();
        }
    }

    @Override public void close() { HdItemBuffers.close(); }
}
