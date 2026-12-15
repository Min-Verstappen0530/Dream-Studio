package dev.physicalcamera;

import com.mojang.blaze3d.opengl.GlDevice;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;

final class CameraGlTarget {
    private CameraGlTarget() {}

    static int framebuffer(RenderTarget target) {
        var device = (GlDevice) RenderSystem.getDevice();
        var colour = (GlTexture) target.getColorTexture();
        return colour.getFbo(device.directStateAccess(), target.getDepthTexture());
    }
}
