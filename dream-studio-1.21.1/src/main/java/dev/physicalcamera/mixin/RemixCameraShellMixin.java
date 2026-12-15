package dev.physicalcamera.mixin;

import dev.physicalcamera.RemixQuadIndex;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.nvidia.rtxremix.minecraft.entity.RemixEntitySubmitter", remap = false)
abstract class RemixCameraShellMixin {
    @Shadow private static boolean standsOnQuad(float[] px,float[] py,float[] pz,int face,
                                               float x,float y,float z,float nx,float ny,float nz) {
        throw new AssertionError();
    }

    @Shadow private static void sharedPositionShellOffsets(float[] px,float[] py,float[] pz,
                                                          float[] nx,float[] ny,float[] nz,int start,int count,
                                                          float depth,float[] ox,float[] oy,float[] oz) {
        throw new AssertionError();
    }

    @Inject(method = "quadShellOffsets", at = @At("HEAD"), cancellable = true)
    private static void physicalCamera$indexDenseShell(float[] px,float[] py,float[] pz,float[] nx,float[] ny,float[] nz,
                                                      int start,int count,float depth,int cardFace,
                                                      float[] ox,float[] oy,float[] oz,CallbackInfo ci) {
        if (count <= 4096) return;
        if (cardFace < 0 && containsMeshTriangles(px,py,pz,start,count)) {
            // Baked triangles repeat the last corner. These surfaces share real
            // mesh vertices, so Remix's rectangular T-junction search is unnecessary.
            sharedPositionShellOffsets(px,py,pz,nx,ny,nz,start,count,depth,ox,oy,oz);
            ci.cancel();
        } else if (RemixQuadIndex.offsets(px,py,pz,nx,ny,nz,start,count,depth,cardFace,ox,oy,oz,
                RemixCameraShellMixin::standsOnQuad)) {
            ci.cancel();
        }
    }

    @Unique
    private static boolean containsMeshTriangles(float[] px,float[] py,float[] pz,int start,int count) {
        int triangles = 0;
        for (int i = start+2; i < start+count-1; i += 4) {
            if (px[i] == px[i+1] && py[i] == py[i+1] && pz[i] == pz[i+1] && ++triangles == 32) return true;
        }
        return false;
    }
}
