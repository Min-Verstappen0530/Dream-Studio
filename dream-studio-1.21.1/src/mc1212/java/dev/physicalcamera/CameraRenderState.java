package dev.physicalcamera;

public interface CameraRenderState {
    PlayerCameraPose.Hold physicalCamera$hold();
    void physicalCamera$hold(PlayerCameraPose.Hold value);
}
