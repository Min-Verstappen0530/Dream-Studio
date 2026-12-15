package dev.physicalcamera.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import dev.physicalcamera.HdItemBuffers;
import net.minecraft.client.renderer.DynamicUniforms;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(RenderType.class)
abstract class HdItemBufferTintMixin {
    @WrapOperation(method = "writeDynamicTransforms", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/renderer/DynamicUniforms;writeTransform(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"))
    private GpuBufferSlice physicalCamera$coating(DynamicUniforms data, Matrix4f modelView,
            Matrix4f texture, Operation<GpuBufferSlice> original) {
        var tint = HdItemBuffers.drawTint();
        return tint == null ? original.call(data,modelView,texture) : data.writeTransform(modelView,tint,new Vector3f(),texture);
    }
}
