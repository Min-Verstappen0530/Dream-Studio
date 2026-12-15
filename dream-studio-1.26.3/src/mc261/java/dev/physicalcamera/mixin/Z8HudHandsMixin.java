package dev.physicalcamera.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import dev.physicalcamera.CameraClient;
import dev.physicalcamera.GroundEquipmentPass;
import dev.physicalcamera.IrisPhotoTarget;
import dev.physicalcamera.Z8PhotoSize;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class Z8HudHandsMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private GameRenderState gameRenderState;
    @Unique private Runnable physicalCamera$deferredHud;
    @Unique private boolean physicalCamera$postHookAvailable;
    @Unique private boolean physicalCamera$capturingFrame;
    @Unique private float physicalCamera$farMetres;
    @Unique private RenderTarget physicalCamera$screenTarget;
    @Unique private RenderTarget physicalCamera$screenColorBackup;
    @Unique private RenderTarget physicalCamera$irisPhotoTarget;
    @Unique private RenderTarget physicalCamera$temporaryPhoto;
    @Unique private boolean physicalCamera$photoAttachmentsActive;
    @Unique private Matrix4f physicalCamera$screenProjection;
    @Unique private double physicalCamera$photoHalfTan;
    @Unique private double physicalCamera$liveHalfTan;
    @Unique private int physicalCamera$screenWidth, physicalCamera$screenHeight;

    @WrapMethod(method = "render", require = 0)
    private void physicalCamera$finishRenderSafely(DeltaTracker dt, boolean renderLevel, Operation<Void> render) {
        try (var drops = physicalCamera$postHookAvailable && physicalCamera$hasWorld()
                && minecraft.getMainRenderTarget().getDepthTextureView() != null
                ? GroundEquipmentPass.begin() : null) {
            physicalCamera$renderWithCamera(() -> render.call(dt,renderLevel));
        }
    }

    @Unique
    private boolean physicalCamera$hasWorld() {
        var camera = gameRenderState.levelRenderState.cameraRenderState;
        return camera != null && camera.initialized;
    }

    @Unique
    private void physicalCamera$renderWithCamera(Runnable render) {
        if (!physicalCamera$postHookAvailable
                || !(CameraClient.needsCleanWorldFrame() || CameraClient.deferIrisCameraHands())
                || !physicalCamera$hasWorld()) {
            if (!CameraClient.reuseIrisPhotoTarget()) physicalCamera$releaseIrisPhotoTarget();
            render.run();
            return;
        }
        physicalCamera$capturingFrame = true;
        try {
            physicalCamera$beginFullPhoto();
            CameraClient.renderCleanWorldFrame(render);
        } finally {
            physicalCamera$capturingFrame = false;
            if (physicalCamera$screenTarget != null) {
                physicalCamera$restoreScreen();
                CameraClient.fallbackToViewport(new IllegalStateException("Photo frame ended before world readback"));
            }
            physicalCamera$deferredHud = null;
            physicalCamera$liveHalfTan = 0;
            if (!CameraClient.reuseIrisPhotoTarget()) physicalCamera$releaseIrisPhotoTarget();
        }
    }

    @WrapOperation(method = "renderLevel", require = 0, at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lorg/joml/Matrix4fc;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;ZLnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;)V"))
    private void physicalCamera$rememberWorldProjection(LevelRenderer level, GraphicsResourceAllocator allocator,
            DeltaTracker dt, boolean outline, CameraRenderState camera, Matrix4fc view, GpuBufferSlice fog,
            Vector4f fogColor, boolean sky, ChunkSectionsToRender chunks, Operation<Void> draw) {
        GroundEquipmentPass.worldProjection(fog);
        draw.call(level,allocator,dt,outline,camera,view,fog,fogColor,sky,chunks);
    }

    @WrapMethod(method = "renderLevel", require = 0)
    private void physicalCamera$projectLiveView(DeltaTracker dt, Operation<Void> render) {
        if (!physicalCamera$capturingFrame || physicalCamera$screenTarget != null) {
            render.call(dt);
            return;
        }
        double aspect = minecraft.getMainRenderTarget().width/(double)minecraft.getMainRenderTarget().height;
        double halfTan = CameraClient.liveProjectionHalfTan(aspect);
        if (halfTan <= 0) {
            render.call(dt);
            return;
        }
        var projection = gameRenderState.levelRenderState.cameraRenderState.projectionMatrix;
        var saved = new Matrix4f(projection);
        try {
            physicalCamera$liveHalfTan = halfTan;
            projection.m00((float)(1/(aspect*halfTan))).m11((float)(1/halfTan));
            render.call(dt);
        } finally {
            projection.set(saved);
        }
    }

    @Unique
    private void physicalCamera$beginFullPhoto() {
        double halfTan = CameraClient.pendingFullPhotoHalfTan();
        if (halfTan <= 0 || !physicalCamera$hasWorld()) {
            return;
        }
        var size = CameraClient.pendingNativePhotoSize();
        var device = RenderSystem.getDevice();
        var colorTexture = minecraft.getMainRenderTarget().getColorTexture();
        var depthTexture = minecraft.getMainRenderTarget().getDepthTexture();
        if (colorTexture == null || depthTexture == null) {
            CameraClient.fallbackToViewport(new IllegalStateException("The active renderer has no colour or depth attachment"));
            return;
        }
        var color = colorTexture.getFormat();
        var depth = depthTexture.getFormat();
        int limit = device.getMaxTextureSize();
        if (limit < Math.max(size.width,size.height)) {
            CameraClient.fallbackToViewport(new IllegalStateException("The GPU texture size limit is "+limit));
            return;
        }
        TextureTarget photo;
        boolean iris = CameraClient.pendingIrisPhoto();
        boolean reuse = iris && CameraClient.reuseIrisPhotoTarget() && IrisPhotoTarget.supported();
        // Keep the main target's identity so renderers can observe texture changes through resize().
        try {
            photo = iris ? null : new TextureTarget("Dream Studio photo",size.width,size.height,true);
            if (reuse) {
                var cached = physicalCamera$irisPhotoTarget;
                if (cached == null || cached.width != size.width || cached.height != size.height
                        || cached.getColorTexture().getFormat() != color || cached.getDepthTexture().getFormat() != depth) {
                    physicalCamera$releaseIrisPhotoTarget();
                    physicalCamera$irisPhotoTarget = new TextureTarget("Dream Studio Iris photo",size.width,size.height,true);
                    org.slf4j.LoggerFactory.getLogger("physical_camera").info("Iris reusable photo target: {}×{}",size.width,size.height);
                }
                IrisPhotoTarget.swap(minecraft.getMainRenderTarget(),physicalCamera$irisPhotoTarget);
                physicalCamera$photoAttachmentsActive = true;
            } else if (iris) {
                var backup = new TextureTarget("Dream Studio viewport",minecraft.getMainRenderTarget().width,minecraft.getMainRenderTarget().height,false);
                try {
                    RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(
                            minecraft.getMainRenderTarget().getColorTexture(), backup.getColorTexture(),
                            0, 0, 0, 0, 0, backup.width, backup.height);
                } catch (RuntimeException error) {
                    backup.destroyBuffers();
                    throw error;
                }
                physicalCamera$screenColorBackup = backup;
            }
        } catch (RuntimeException error) {
            CameraClient.fallbackToViewport(error);
            return;
        }
        var window = gameRenderState.windowRenderState;
        var camera = gameRenderState.levelRenderState.cameraRenderState;
        physicalCamera$screenTarget = minecraft.getMainRenderTarget();
        physicalCamera$screenWidth = window.width;
        physicalCamera$screenHeight = window.height;
        physicalCamera$screenProjection = new Matrix4f(camera.projectionMatrix);
        physicalCamera$photoHalfTan = halfTan;
        if (!reuse && iris) {
            try {
                minecraft.getMainRenderTarget().resize(size.width,size.height);
            } catch (RuntimeException error) {
                physicalCamera$restoreScreen();
                CameraClient.fallbackToViewport(error);
                return;
            }
        } else if (!reuse) {
            IrisPhotoTarget.swapAttachments(minecraft.getMainRenderTarget(), photo);
            physicalCamera$temporaryPhoto = photo;
        }
        camera.projectionMatrix.setPerspective((float)(2*Math.atan(physicalCamera$photoHalfTan)),
                size.width/(float)size.height,camera.depthFar,Camera.PROJECTION_Z_NEAR,false);
        window.width = size.width;
        window.height = size.height;
    }

    @Unique
    private void physicalCamera$releaseIrisPhotoTarget() {
        var target = physicalCamera$irisPhotoTarget;
        if (target != null) {
            physicalCamera$irisPhotoTarget = null;
            target.destroyBuffers();
        }
    }

    @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
    private void physicalCamera$steadyView(CameraRenderState camera,PoseStack pose,CallbackInfo info) {
        if (CameraClient.hasZ8View()) info.cancel();
    }

    @Inject(method = "close", at = @At("HEAD"), require = 0)
    private void physicalCamera$closePhotoTarget(CallbackInfo callback) {
        physicalCamera$releaseIrisPhotoTarget();
    }

    @ModifyExpressionValue(method = "renderItemInHand", require = 0, at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;isHudHidden:Z"))
    private boolean physicalCamera$showMonitorHands(boolean hudHidden) {
        return hudHidden && !CameraClient.showZ8Monitor();
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/renderer/GameRenderer;renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;FLorg/joml/Matrix4fc;)V"))
    private void physicalCamera$deferHands(GameRenderer renderer, CameraRenderState camera, float delta,
            Matrix4fc view, Operation<Void> renderHands) {
        if (physicalCamera$capturingFrame) {
            physicalCamera$farMetres = camera.depthFar;
            if (CameraClient.showZ8Monitor()) {
                physicalCamera$deferredHud = () -> renderHands.call(renderer,camera,delta,view);
            }
        } else {
            renderHands.call(renderer,camera,delta,view);
        }
    }

    @Inject(method = "render", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/fog/FogRenderer;endFrame()V"))
    private void physicalCamera$copyWorldFrame(CallbackInfo callback) {
        physicalCamera$postHookAvailable = true;
        GroundEquipmentPass.draw((GameRenderer)(Object)this,minecraft.getMainRenderTarget());
        if (!physicalCamera$capturingFrame) return;
        try {
            boolean fullPhoto = physicalCamera$screenTarget != null;
            CameraClient.onRenderedFrame(minecraft.getMainRenderTarget(),physicalCamera$farMetres,
                    fullPhoto ? physicalCamera$photoHalfTan : physicalCamera$liveHalfTan,fullPhoto);
        } finally {
            physicalCamera$restoreScreen();
        }
        if (physicalCamera$deferredHud != null) {
            Runnable hud = physicalCamera$deferredHud;
            physicalCamera$deferredHud = null;
            CameraClient.drawDeferredHands(hud);
        }
    }

    @Unique
    private void physicalCamera$restoreScreen() {
        if (physicalCamera$screenTarget == null) {
            return;
        }
        gameRenderState.windowRenderState.width = physicalCamera$screenWidth;
        gameRenderState.windowRenderState.height = physicalCamera$screenHeight;
        gameRenderState.levelRenderState.cameraRenderState.projectionMatrix.set(physicalCamera$screenProjection);
        physicalCamera$screenTarget = null;
        physicalCamera$screenProjection = null;
        physicalCamera$photoHalfTan = 0;
        if (physicalCamera$photoAttachmentsActive) {
            IrisPhotoTarget.swap(minecraft.getMainRenderTarget(),physicalCamera$irisPhotoTarget);
            physicalCamera$photoAttachmentsActive = false;
        } else if (physicalCamera$screenColorBackup != null) {
            var backup = physicalCamera$screenColorBackup;
            physicalCamera$screenColorBackup = null;
            try {
                minecraft.getMainRenderTarget().resize(backup.width,backup.height);
                RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(
                        backup.getColorTexture(), minecraft.getMainRenderTarget().getColorTexture(),
                        0, 0, 0, 0, 0, backup.width, backup.height);
            } finally {
                backup.destroyBuffers();
            }
        } else if (physicalCamera$temporaryPhoto != null) {
            var photo = physicalCamera$temporaryPhoto;
            physicalCamera$temporaryPhoto = null;
            IrisPhotoTarget.swapAttachments(minecraft.getMainRenderTarget(), photo);
            photo.destroyBuffers();
        }
    }
}
