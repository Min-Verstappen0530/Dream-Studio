package dev.physicalcamera;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** The client UI and input calls that differ across the 26.x releases. */
final class CameraPlatform {
    private CameraPlatform() {}

    static Camera camera(Minecraft client) { return client.gameRenderer.mainCamera(); }
    static RenderTarget target(Minecraft client) { return client.gameRenderer.mainRenderTarget(); }
    static Screen screen(Minecraft client) { return client.gui.screen(); }
    static void show(Minecraft client, Screen screen) { client.gui.setScreen(screen); }
    static boolean hudHidden(Minecraft client) { return client.gui.hud.isHidden(); }
    static void toggleHud(Minecraft client) { client.gui.hud.toggle(); }
    static void trimItemBuffers() { HdItemBuffers.trim(); }

    static void syncMovement(Minecraft client, KeyMapping binding) {
        var key = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(binding);
        if (key.getType() == InputConstants.Type.KEYSYM && key.getValue() >= 0) {
            binding.setDown(InputConstants.isKeyDown(client.getWindow(),key.getValue()));
        }
    }
}
