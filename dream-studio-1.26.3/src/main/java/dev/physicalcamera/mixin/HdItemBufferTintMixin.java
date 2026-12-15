package dev.physicalcamera.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import dev.physicalcamera.HdItemBuffers;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(RenderType.class)
abstract class HdItemBufferTintMixin {
    @WrapOperation(method = "writeDynamicTransforms", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/renderer/DynamicGpuData;writeTransform(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"))
    private GpuBufferSlice physicalCamera$coating(DynamicGpuData data, Matrix4f modelView,
            Matrix4f texture, Operation<GpuBufferSlice> original) {
        var tint = HdItemBuffers.drawTint();
        return tint == null ? original.call(data,modelView,texture) : data.writeTransform(modelView,tint,new Vector3f(),texture);
    }
}
