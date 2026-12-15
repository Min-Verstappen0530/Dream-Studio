package dev.physicalcamera;

import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;

final class MenuOpening {
    private MenuOpening() {}

    interface Position extends ExtendedScreenHandlerFactory<BlockPos> {}
    interface Slot extends ExtendedScreenHandlerFactory<Integer> {}

    @FunctionalInterface
    interface Factory<M extends AbstractContainerMenu, D> {
        M create(int id, Inventory inventory, D openingData);
    }

    static <M extends AbstractContainerMenu> MenuType<M> position(Factory<M, BlockPos> factory) {
        return new ExtendedScreenHandlerType<>(factory::create, BlockPos.STREAM_CODEC.cast());
    }

    static <M extends AbstractContainerMenu> MenuType<M> slot(Factory<M, Integer> factory) {
        return new ExtendedScreenHandlerType<>(factory::create, ByteBufCodecs.VAR_INT.cast());
    }
}
