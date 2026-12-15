package dev.physicalcamera;

import com.mojang.blaze3d.pipeline.RenderTarget;
import java.util.concurrent.CompletableFuture;
import org.lwjgl.opengl.GL30;

final class DepthReadback {
    private DepthReadback() {}

    static CompletableFuture<Z8Depth> capture(RenderTarget target, float farMetres) {
        return capture(target,farMetres,new Z8ReadRegion(0,0,target.width,target.height),IrisCompatibility.depthViewport());
    }

    static CompletableFuture<Z8Depth> capture(RenderTarget target, float farMetres, Z8ReadRegion colour, Z8Depth.Viewport view) {
        var region = view.depthRegion(target.width,target.height,colour);
        if (!target.useDepth || farMetres <= CameraRender1211.NEAR) {
            return CompletableFuture.completedFuture(null);
        }
        int width = region.width(), height = region.height();
        float offsetX = colour.x()*view.scaleX()-region.x()+view.offsetU()*target.width;
        float offsetY = region.bottom(target.height)+height-(target.height-colour.y())*view.scaleY()
                -view.offsetV()*target.height;
        return FrameReadback.read(target,region,GL30.GL_DEPTH_COMPONENT,GL30.GL_FLOAT,buffer -> {
            var raw = buffer.asFloatBuffer();
            float[] values = new float[width*height];
            float nearInverse = 1/CameraRender1211.NEAR;
            float farInverse = 1/farMetres;
            boolean hasGeometry = false;
            for (int y = 0; y < height; y++) {
                int source = (height-1-y)*width;
                for (int x = 0; x < width; x++) {
                    float depth = raw.get(source+x);
                    if (depth >= 0 && depth < 1) {
                        // 1.21.1 stores conventional OpenGL depth, with 1 at the far plane.
                        values[y*width+x] = Math.fma(1-depth,nearInverse-farInverse,farInverse);
                        hasGeometry = true;
                    }
                }
            }
            return hasGeometry ? new Z8Depth(width,height,values,offsetX,offsetY) : null;
        });
    }
}
