package dev.physicalcamera;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.server.level.ServerPlayer;

final class CameraPosePacket {
    private CameraPosePacket() {}

    static void register() {
        Map<ServerPlayer,View> posed = new WeakHashMap<>();
        CameraPackets.registerClientbound(View.TYPE);
        CameraPackets.receive(Change.TYPE,(change,player) -> {
            int focal = CameraEquipment.focalOf(player.getMainHandItem());
            if (focal < 0) focal = CameraEquipment.focalOf(player.getOffhandItem());
            boolean holding = focal >= 0 && player.isAlive() && !player.isSpectator();
            var next = new View(player.getUUID(),holding && change.raised(),
                    holding && change.raised() && change.shutter(),holding ? CameraMath.clamp(change.zoom(),0,100) : 0,holding ? focal : -1);
            var saved = new View(next.player(),next.raised(),false,next.zoom(),next.focal());
            var previous = posed.get(player);
            if (holding) posed.put(player,saved);
            else posed.remove(player);
            if (!next.shutter() && saved.equals(previous)) return;
            for (var watcher : PlayerLookup.tracking(player)) send(watcher,next);
        });
        EntityTrackingEvents.START_TRACKING.register((entity,watcher) -> {
            if (entity instanceof ServerPlayer cameraPlayer) {
                var view = posed.get(cameraPlayer);
                if (view != null && (view.raised() || view.zoom() != 0)) send(watcher,view);
            }
        });
    }

    private static void send(ServerPlayer player, View view) {
        if (CameraPackets.canSend(player,View.TYPE)) CameraPackets.send(player,View.TYPE,view);
    }

    record Change(boolean raised, boolean shutter, int zoom) {
        static final CameraPacket<Change> TYPE = new CameraPacket<>(CameraEquipment.id("camera_pose"),
                buffer -> new Change(buffer.readBoolean(), buffer.readBoolean(), buffer.readVarInt()),
                (buffer, value) -> {
                    buffer.writeBoolean(value.raised());
                    buffer.writeBoolean(value.shutter());
                    buffer.writeVarInt(value.zoom());
                });
    }

    record View(UUID player, boolean raised, boolean shutter, int zoom, int focal) {
        static final CameraPacket<View> TYPE = new CameraPacket<>(CameraEquipment.id("camera_pose_view"),
                buffer -> new View(buffer.readUUID(), buffer.readBoolean(), buffer.readBoolean(), buffer.readVarInt(), buffer.readVarInt()),
                (buffer, value) -> {
                    buffer.writeUUID(value.player());
                    buffer.writeBoolean(value.raised());
                    buffer.writeBoolean(value.shutter());
                    buffer.writeVarInt(value.zoom());
                    buffer.writeVarInt(value.focal());
                });
    }
}
