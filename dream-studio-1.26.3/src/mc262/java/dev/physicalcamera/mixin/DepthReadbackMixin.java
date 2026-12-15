package dev.physicalcamera.mixin;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.textures.GpuTexture;
import dev.physicalcamera.CameraClient;
import org.lwjgl.opengl.GL30C;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.mojang.blaze3d.opengl.GlCommandEncoder")
abstract class DepthReadbackMixin {
    @Inject(method = "copyTextureToBuffer(Lcom/mojang/blaze3d/textures/GpuTexture;Lcom/mojang/blaze3d/buffers/GpuBuffer;JLjava/lang/Runnable;IIIII)V",
            at = @At(value = "INVOKE", target =
                    "Lcom/mojang/blaze3d/opengl/GlStateManager;_readPixels(IIIIIIJ)V"))
    private void physicalCamera$bindDepth(GpuTexture source, GpuBuffer buffer, long offset, Runnable callback,
            int mip, int x, int y, int width, int height, CallbackInfo info) {
        if (!CameraClient.ownsDepthReadback(buffer)) return;
        GL30C.glFramebufferTexture2D(GL30C.GL_READ_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL30C.GL_TEXTURE_2D, 0, mip);
        GL30C.glFramebufferTexture2D(GL30C.GL_READ_FRAMEBUFFER, GL30C.GL_DEPTH_ATTACHMENT, GL30C.GL_TEXTURE_2D,
                ((GlTexture) source).glId(), mip);
        physicalCamera$readAttachment(GL30C.GL_NONE);
    }

    @Inject(method = "copyTextureToBuffer(Lcom/mojang/blaze3d/textures/GpuTexture;Lcom/mojang/blaze3d/buffers/GpuBuffer;JLjava/lang/Runnable;IIIII)V",
            at = @At(value = "INVOKE", target =
                    "Lcom/mojang/blaze3d/opengl/GlStateManager;_readPixels(IIIIIIJ)V", shift = At.Shift.AFTER))
    private void physicalCamera$restoreColour(GpuTexture source, GpuBuffer buffer, long offset, Runnable callback,
            int mip, int x, int y, int width, int height, CallbackInfo info) {
        if (!CameraClient.ownsDepthReadback(buffer)) return;
        GL30C.glFramebufferTexture2D(GL30C.GL_READ_FRAMEBUFFER, GL30C.GL_DEPTH_ATTACHMENT, GL30C.GL_TEXTURE_2D, 0, mip);
        physicalCamera$readAttachment(GL30C.GL_COLOR_ATTACHMENT0);
    }

    @org.spongepowered.asm.mixin.Unique
    private static void physicalCamera$readAttachment(int attachment) {
        int previousDraw = GL30C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
        int read = GL30C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
        try {
            GL30C.glReadBuffer(attachment);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, read);
            GL30C.glDrawBuffer(attachment);
        } finally {
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, previousDraw);
        }
    }
}
