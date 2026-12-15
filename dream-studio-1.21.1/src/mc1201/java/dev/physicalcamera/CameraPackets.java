package dev.physicalcamera;

import java.util.function.BiConsumer;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

final class CameraPackets {
    private CameraPackets() {}

    static <T> void receive(CameraPacket<T> packet, BiConsumer<T, ServerPlayer> handle) {
        ServerPlayNetworking.registerGlobalReceiver(packet.id(), (server, player, listener, buffer, sender) -> {
            T data = packet.read().apply(buffer);
            server.execute(() -> {
                if (server.getPlayerList().getPlayer(player.getUUID()) == player) handle.accept(data, player);
            });
        });
    }

    static void registerClientbound(CameraPacket<?> packet) {
        // Fabric 1.20.1 advertises receive channels when the client registers a listener.
    }

    static boolean canSend(ServerPlayer player, CameraPacket<?> packet) {
        return ServerPlayNetworking.canSend(player, packet.id());
    }

    static <T> void send(ServerPlayer player, CameraPacket<T> packet, T data) {
        var buffer = PacketByteBufs.create();
        packet.write().accept(buffer, data);
        ServerPlayNetworking.send(player, packet.id(), buffer);
    }
}
