package dev.physicalcamera;

import java.util.function.BiConsumer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.Minecraft;

final class ClientCameraPackets {
    private ClientCameraPackets() {}

    static <T> void receive(CameraPacket<T> packet, BiConsumer<T, Minecraft> handle) {
        ClientPlayNetworking.registerGlobalReceiver(packet.id(), (client, listener, buffer, sender) -> {
            T data = packet.read().apply(buffer);
            client.execute(() -> {
                if (client.getConnection() == listener) handle.accept(data, client);
            });
        });
    }

    static boolean canSend(CameraPacket<?> packet) {
        return ClientPlayNetworking.canSend(packet.id());
    }

    static <T> void send(CameraPacket<T> packet, T data) {
        var buffer = PacketByteBufs.create();
        packet.write().accept(buffer, data);
        ClientPlayNetworking.send(packet.id(), buffer);
    }
}
