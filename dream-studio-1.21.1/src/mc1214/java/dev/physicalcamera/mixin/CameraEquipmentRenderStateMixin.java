package dev.physicalcamera.mixin;

import dev.physicalcamera.CameraEquipmentRenderState;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.client.renderer.entity.state.ItemFrameRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin({ItemEntityRenderState.class, ItemFrameRenderState.class})
abstract class CameraEquipmentRenderStateMixin implements CameraEquipmentRenderState {
    @Unique private boolean dreamStudio$cameraEquipment;

    @Override
    public boolean dreamStudio$isCameraEquipment() {
        return dreamStudio$cameraEquipment;
    }

    @Override
    public void dreamStudio$setCameraEquipment(boolean equipment) {
        dreamStudio$cameraEquipment = equipment;
    }
}
