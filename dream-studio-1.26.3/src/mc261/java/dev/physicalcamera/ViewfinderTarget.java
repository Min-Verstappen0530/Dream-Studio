package dev.physicalcamera;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.textures.FilterMode;
import java.util.OptionalInt;
import java.util.OptionalDouble;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.lwjgl.system.MemoryStack;

/** Scales the live camera crop on the GPU before readback. */
final class ViewfinderTarget implements AutoCloseable {
    private static final RenderPipeline COLOUR = pipeline(false);
    private static final RenderPipeline COLOUR_AND_DEPTH = pipeline(true);
    private RenderTarget target;
    private boolean unavailable;

    static final FilterMode PREVIEW_FILTER = FilterMode.LINEAR;

    static boolean canReadColour(RenderTarget source) {
        return source.getColorTexture().getFormat() == TextureFormat.RGBA8;
    }

    static GpuBuffer colourBuffer(int width, int height) {
        return RenderSystem.getDevice().createBuffer(() -> "Dream Studio viewfinder colour",
                GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST,(long)width*height*Integer.BYTES);
    }

    static GpuBuffer.MappedView mapRead(GpuBuffer buffer) {
        return RenderSystem.getDevice().createCommandEncoder().mapBuffer(buffer,true,false);
    }

    static void uploadPixels(DynamicTexture texture, int[] rgba) {
        // Each int stores R, G, B, A from most to least significant byte.
        var image = texture.getPixels();
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int pixel = rgba[y * image.getWidth() + x];
                image.setPixel(x, y, (pixel >>> 8) | (pixel << 24));
            }
        }
        texture.upload();
    }

    RenderTarget copy(RenderTarget source, Z8ReadRegion region, int width, int height, boolean depth,
                      Z8Depth.Viewport depthView) {
        if (unavailable || source.getColorTextureView() == null) return null;
        boolean hasDepth = depth && source.getDepthTextureView() != null
                && source.getDepthTexture().getFormat() == TextureFormat.DEPTH32;
        if (region.width() == width && source.getColorTexture().getFormat() == TextureFormat.RGBA8
                && (!hasDepth || !depthView.remapped())) return null;
        try {
            if (target == null || target.useDepth != hasDepth) {
                close();
                target = new TextureTarget("Dream Studio viewfinder",width,height,hasDepth);
            } else if (target.width != width || target.height != height) {
                target.resize(width,height);
            }
            var pipeline = (hasDepth ? COLOUR_AND_DEPTH : COLOUR);
            var device = RenderSystem.getDevice();
            var encoder = device.createCommandEncoder();
            try (var stack = MemoryStack.stackPush()) {
                var values = stack.malloc(8*Float.BYTES);
                values.putFloat(region.x()/(float)source.width)
                        .putFloat(region.bottom(source.height)/(float)source.height)
                        .putFloat(region.width()/(float)source.width)
                        .putFloat(region.height()/(float)source.height)
                        .putFloat(depthView.scaleX()).putFloat(depthView.scaleY())
                        .putFloat(depthView.offsetU()).putFloat(depthView.offsetV()).flip();
                var crop = device.createBuffer(() -> "Dream Studio viewfinder crop", GpuBuffer.USAGE_UNIFORM, values);
                var samplers = RenderSystem.getSamplerCache();
                try (crop; var pass = encoder.createRenderPass(() -> "Dream Studio viewfinder crop",
                        target.getColorTextureView(),OptionalInt.empty(),target.getDepthTextureView(),OptionalDouble.empty())) {
                    pass.setPipeline(pipeline);
                    pass.setUniform("ViewfinderCrop",crop);
                    pass.bindTexture("ViewColour",source.getColorTextureView(),samplers.getClampToEdge(FilterMode.LINEAR));
                    if (hasDepth) {
                        pass.bindTexture("ViewDepth",source.getDepthTextureView(),samplers.getClampToEdge(FilterMode.NEAREST));
                    }
                    pass.draw(0,3);
                }
            }
            return target;
        } catch (RuntimeException failure) {
            unavailable = true;
            close();
            org.slf4j.LoggerFactory.getLogger("physical_camera").warn("Viewfinder crop pass unavailable",failure);
            return null;
        }
    }

    private static RenderPipeline pipeline(boolean depth) {
        var builder = RenderPipeline.builder()
                .withLocation(CameraEquipment.id("pipeline/viewfinder_" + (depth ? "depth" : "colour")))
                .withVertexShader("core/screenquad")
                .withFragmentShader(CameraEquipment.id("core/viewfinder_copy"))
                .withVertexFormat(com.mojang.blaze3d.vertex.DefaultVertexFormat.EMPTY, com.mojang.blaze3d.vertex.VertexFormat.Mode.TRIANGLES)
                .withUniform("ViewfinderCrop",UniformType.UNIFORM_BUFFER).withSampler("ViewColour")
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withCull(false);
        if (depth) {
            builder.withSampler("ViewDepth");
            builder.withShaderDefine("VIEW_DEPTH")
                    .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS,true));
        }
        return builder.build();
    }

    @Override public void close() {
        if (target != null) {
            target.destroyBuffers();
            target = null;
        }
    }
}
