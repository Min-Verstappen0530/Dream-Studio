package dev.physicalcamera;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.nbt.CompoundTag;

final class PrinterJob extends WorkstationJob {
    final SimpleContainer inventory = new SimpleContainer(PrinterMenu.SLOTS) {
        @Override public void setChanged() {
            super.setChanged();
            PrinterJob.this.setChanged();
        }
        @Override public boolean stillValid(Player player) {
            return level!=null && level.getBlockEntity(worldPosition)==PrinterJob.this
                    && player.distanceToSqr(worldPosition.getX()+.5,worldPosition.getY()+.5,worldPosition.getZ()+.5)<=64;
        }
    };
    PrinterJob(BlockPos pos,BlockState state) { super(PrinterBlock.ENTITY,pos,state); }
    void dropContents() {
        BlockPos pos=worldPosition;
        if (level!=null && !level.isClientSide()) {
            Containers.dropContents(level,pos,inventory);

        }

    }
    @Override protected void saveJob(CompoundTag tag,ItemStorage storage) {
        storage.save(tag,inventory);
    }
    @Override protected void loadJob(CompoundTag tag,ItemStorage storage) {
        storage.load(tag,inventory);
    }
    @Override public BlockPos getScreenOpeningData(ServerPlayer player) { return worldPosition; }
    @Override public Component getDisplayName() { return Component.translatable("block.physical_camera.photo_printer"); }
    @Override public AbstractContainerMenu createMenu(int id,Inventory bag,Player player) { return new PrinterMenu(id,bag,inventory); }
    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level != null && !level.isClientSide()) dropContents();
        super.preRemoveSideEffects(pos, state);
    }
}
