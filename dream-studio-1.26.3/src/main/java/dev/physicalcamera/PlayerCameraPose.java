package dev.physicalcamera;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

public final class PlayerCameraPose {
    private static final Map<UUID,Remote> observed = new HashMap<>();
    private static CameraPoseMotion local = new CameraPoseMotion();
    private static boolean aiming, shutter;
    private static int lastFocal = -1;
    private static CameraPosePacket.Change sent;
    private record Remote(CameraPoseMotion motion, int focal, int zoom) {}

    public record Hold(ItemStack stack, int focal, double zoom, float lift, float release) {}

    private PlayerCameraPose() {}

    static void register() {
        ClientPlayNetworking.registerGlobalReceiver(CameraPosePacket.View.TYPE,(view,context) -> {
            var previous = observed.get(view.player());
            if (previous == null && !view.raised() && view.zoom() == 0) return;
            var motion = previous == null ? new CameraPoseMotion() : previous.motion();
            motion.aim(view.raised());
            if (view.shutter()) motion.shutter();
            observed.put(view.player(),new Remote(motion,view.focal(),view.zoom()));
        });
        ClientEntityEvents.ENTITY_UNLOAD.register((entity,level) -> {
            if (entity instanceof Player) observed.remove(entity.getUUID());
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler,client) -> {
            observed.clear();
            local = new CameraPoseMotion();
            aiming = shutter = false;
            lastFocal = -1;
            sent = null;
        });
    }

    static void aim(boolean raised) {
        aiming = raised;
        local.aim(raised);
    }

    static void shutter() {
        shutter = true;
        local.shutter();
    }

    static float lift() { return local.lift(); }
    static float release() { return local.release(); }

    static void sync(int focal, double zoom) {
        if (!ClientPlayNetworking.canSend(CameraPosePacket.Change.TYPE)) return;
        var next = new CameraPosePacket.Change(aiming && focal >= 0,shutter && focal >= 0,(int)Math.round(100*zoom));
        if (focal != lastFocal || !next.equals(sent)) {
            ClientPlayNetworking.send(next);
            sent = shutter ? new CameraPosePacket.Change(next.raised(),false,next.zoom()) : next;
            lastFocal = focal;
        }
        shutter = false;
    }

    public static Hold held(Player player, float partialTick) {
        if (!player.isAlive() || player.isSpectator() || player.isSleeping() || player.isFallFlying()
                || player.isAutoSpinAttack() || player.getSwimAmount(partialTick) > .2f) return null;
        if (player.isUsingItem() && CameraEquipment.focalOf(player.getUseItem()) < 0) return null;
        var stack = player.getMainHandItem();
        int focal = CameraEquipment.focalOf(stack);
        if (focal < 0) {
            stack = player.getOffhandItem();
            focal = CameraEquipment.focalOf(stack);
            if (focal < 0) return null;
        }
        if (player == Minecraft.getInstance().player) {
            return new Hold(stack,focal,focal > 0 ? CameraClient.zoomFraction(focal) : 0,lift(),release());
        }
        var remote = observed.get(player.getUUID());
        double zoom = focal > 0 ? ZoomLens.fromMountedFocal(focal).fraction(focal) : 0;
        return new Hold(stack,focal,remote != null && remote.focal() == focal ? remote.zoom()/100.0 : zoom,
                remote == null ? 0 : remote.motion().lift(),remote == null ? 0 : remote.motion().release());
    }
}
