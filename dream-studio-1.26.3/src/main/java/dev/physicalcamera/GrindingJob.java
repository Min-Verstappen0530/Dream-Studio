package dev.physicalcamera;

import net.fabricmc.fabric.api.menu.v1.ExtendedMenuProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.*;

final class GrindingJob extends BlockEntity implements ExtendedMenuProvider<BlockPos> {
    static final int DURATION = 150 * 20;
    int elapsed;
    final SimpleContainer inventory = new SimpleContainer(GrindingMenu.SLOTS) {
        @Override public void setChanged() {
            super.setChanged();
            GrindingJob.this.setChanged();
        }
        @Override public boolean stillValid(Player player) {
            return level!=null && level.getBlockEntity(worldPosition)==GrindingJob.this
                    && player.distanceToSqr(worldPosition.getX()+.5,worldPosition.getY()+.5,worldPosition.getZ()+.5)<=64;
        }
    };
    final net.minecraft.world.inventory.ContainerData meters=new net.minecraft.world.inventory.ContainerData() {
        public int getCount() { return 1; }
        public int get(int i) { return elapsed; }
        public void set(int i,int value) {}
    };
    GrindingJob(BlockPos pos,BlockState state) { super(GrindingBlock.ENTITY,pos,state); }
    private void displayWorking(boolean working) {
        if (getBlockState().getValue(GrindingBlock.WORKING) == working) return;
        for (int part = 0; part < 2; part++) {
            var pos = worldPosition.above(part);
            var state = level.getBlockState(pos);
            if (state.is(GrindingBlock.BLOCK) && state.getValue(GrindingBlock.PART) == part)
                level.setBlock(pos, state.setValue(GrindingBlock.WORKING, working), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    void advance() {
        Item product = GrindingMaterials.output(inventory.getItem(GrindingMenu.INPUT));
        if (product == null) {
            displayWorking(false);
            return;
        }
        ItemStack output = inventory.getItem(GrindingMenu.OUTPUT);
        ItemStack result = new ItemStack(product);
        if (!output.isEmpty() && (!ItemStack.isSameItemSameComponents(output, result)
                || output.getCount() >= output.getMaxStackSize())) {
            displayWorking(false);
            return;
        }

        if (elapsed == 0) {
            if (!inventory.getItem(GrindingMenu.POWER).is(Items.REDSTONE_TORCH)) {
                displayWorking(false);
                return;
            }
            inventory.removeItem(GrindingMenu.POWER, 1);
        }
        if (++elapsed == DURATION) {
            inventory.removeItem(GrindingMenu.INPUT, 1);
            if (output.isEmpty()) inventory.setItem(GrindingMenu.OUTPUT, result);
            else output.grow(1);
            elapsed = 0;
        }
        displayWorking(elapsed > 0);
        setChanged();
    }

    @Override public void preRemoveSideEffects(BlockPos pos,BlockState state) {
        if (level!=null && !level.isClientSide()) {
            Containers.dropContents(level,pos,inventory);

        }
        super.preRemoveSideEffects(pos,state);
    }
    @Override protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        ContainerHelper.saveAllItems(out,inventory.getItems());
        out.putInt("Elapsed", elapsed);
    }
    @Override protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        ContainerHelper.loadAllItems(in,inventory.getItems());
        elapsed = Math.clamp(in.getIntOr("Elapsed", 0), 0, DURATION-1);
    }
    @Override public BlockPos getScreenOpeningData(ServerPlayer player) { return worldPosition; }
    @Override public Component getDisplayName() { return Component.translatable("block.physical_camera.lens_grinding_station"); }
    @Override public AbstractContainerMenu createMenu(int id,Inventory bag,Player player) { return new GrindingMenu(id,bag,inventory,meters); }
}
