package dev.physicalcamera;

import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;

final class MenuOpening {
    private MenuOpening() {}

    interface Position extends ExtendedScreenHandlerFactory {
        BlockPos getScreenOpeningData(ServerPlayer player);

        @Override default void writeScreenOpeningData(ServerPlayer player, FriendlyByteBuf buffer) {
            buffer.writeBlockPos(getScreenOpeningData(player));
        }
    }

    interface Slot extends ExtendedScreenHandlerFactory {
        Integer getScreenOpeningData(ServerPlayer player);

        @Override default void writeScreenOpeningData(ServerPlayer player, FriendlyByteBuf buffer) {
            buffer.writeVarInt(getScreenOpeningData(player));
        }
    }

    @FunctionalInterface
    interface Factory<M extends AbstractContainerMenu, D> {
        M create(int id, Inventory inventory, D openingData);
    }

    static <M extends AbstractContainerMenu> MenuType<M> position(Factory<M, BlockPos> factory) {
        return new ExtendedScreenHandlerType<>((id, inventory, buffer) ->
                factory.create(id, inventory, buffer.readBlockPos()));
    }

    static <M extends AbstractContainerMenu> MenuType<M> slot(Factory<M, Integer> factory) {
        return new ExtendedScreenHandlerType<>((id, inventory, buffer) ->
                factory.create(id, inventory, buffer.readVarInt()));
    }
}
