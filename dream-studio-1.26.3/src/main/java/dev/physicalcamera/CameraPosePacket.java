package dev.physicalcamera;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

final class CameraPosePacket {
    private CameraPosePacket() {}

    static void register() {
        Map<ServerPlayer,View> posed = new WeakHashMap<>();
        PayloadTypeRegistry.serverboundPlay().register(Change.TYPE,Change.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(View.TYPE,View.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Change.TYPE,(change,context) -> {
            var player = context.player();
            int focal = CameraEquipment.focalOf(player.getMainHandItem());
            if (focal < 0) focal = CameraEquipment.focalOf(player.getOffhandItem());
            boolean holding = focal >= 0 && player.isAlive() && !player.isSpectator();
            var next = new View(player.getUUID(),holding && change.raised(),
                    holding && change.raised() && change.shutter(),holding ? Math.clamp(change.zoom(),0,100) : 0,holding ? focal : -1);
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
        if (ServerPlayNetworking.canSend(player,View.TYPE)) ServerPlayNetworking.send(player,view);
    }

    record Change(boolean raised, boolean shutter, int zoom) implements CustomPacketPayload {
        static final Type<Change> TYPE = new Type<>(CameraEquipment.id("camera_pose"));
        static final StreamCodec<FriendlyByteBuf,Change> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL,Change::raised,ByteBufCodecs.BOOL,Change::shutter,
                ByteBufCodecs.VAR_INT,Change::zoom,Change::new);
        @Override public Type<Change> type() { return TYPE; }
    }

    record View(UUID player, boolean raised, boolean shutter, int zoom, int focal) implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(CameraEquipment.id("camera_pose_view"));
        static final StreamCodec<FriendlyByteBuf,View> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC,View::player,ByteBufCodecs.BOOL,View::raised,
                ByteBufCodecs.BOOL,View::shutter,ByteBufCodecs.VAR_INT,View::zoom,
                ByteBufCodecs.VAR_INT,View::focal,View::new);
        @Override public Type<View> type() { return TYPE; }
    }
}
