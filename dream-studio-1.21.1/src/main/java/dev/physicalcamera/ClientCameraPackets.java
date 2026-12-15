package dev.physicalcamera;

import java.util.function.BiConsumer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;

final class ClientCameraPackets {
    private ClientCameraPackets() {}

    static <T> void receive(CameraPacket<T> packet, BiConsumer<T, Minecraft> handle) {
        ClientPlayNetworking.registerGlobalReceiver(packet.type, (message, context) ->
                handle.accept(message.data(), context.client()));
    }

    static boolean canSend(CameraPacket<?> packet) {
        return ClientPlayNetworking.canSend(packet.type);
    }

    static <T> void send(CameraPacket<T> packet, T data) {
        ClientPlayNetworking.send(packet.message(data));
    }
}
