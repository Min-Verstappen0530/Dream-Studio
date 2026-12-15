package dev.physicalcamera;

import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

final class CameraPacket<T> {
    final CustomPacketPayload.Type<Message<T>> type;
    final StreamCodec<RegistryFriendlyByteBuf, Message<T>> codec;

    CameraPacket(ResourceLocation id, Function<FriendlyByteBuf, T> read, BiConsumer<FriendlyByteBuf, T> write) {
        type = new CustomPacketPayload.Type<>(id);
        codec = StreamCodec.of((buffer, message) -> write.accept(buffer, message.data()), buffer -> message(read.apply(buffer)));
    }

    Message<T> message(T data) {
        return new Message<>(type, data);
    }

    record Message<T>(CustomPacketPayload.Type<Message<T>> type, T data) implements CustomPacketPayload {}
}
