package dev.physicalcamera;

import java.util.function.BiConsumer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

final class CameraPackets {
    private CameraPackets() {}

    static <T> void receive(CameraPacket<T> packet, BiConsumer<T, ServerPlayer> handle) {
        PayloadTypeRegistry.playC2S().register(packet.type, packet.codec);
        ServerPlayNetworking.registerGlobalReceiver(packet.type, (message, context) ->
                handle.accept(message.data(), context.player()));
    }

    static <T> void registerClientbound(CameraPacket<T> packet) {
        PayloadTypeRegistry.playS2C().register(packet.type, packet.codec);
    }

    static boolean canSend(ServerPlayer player, CameraPacket<?> packet) {
        return ServerPlayNetworking.canSend(player, packet.type);
    }

    static <T> void send(ServerPlayer player, CameraPacket<T> packet, T data) {
        ServerPlayNetworking.send(player, packet.message(data));
    }
}
