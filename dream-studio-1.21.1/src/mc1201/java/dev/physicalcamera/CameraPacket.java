package dev.physicalcamera;

import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

record CameraPacket<T>(ResourceLocation id, Function<FriendlyByteBuf, T> read,
                       BiConsumer<FriendlyByteBuf, T> write) {}
