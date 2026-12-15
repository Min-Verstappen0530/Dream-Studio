package dev.physicalcamera;



public interface CameraHoldingState {
    PlayerCameraPose.Hold physicalCamera$hold();
    void physicalCamera$hold(PlayerCameraPose.Hold hold);
}
