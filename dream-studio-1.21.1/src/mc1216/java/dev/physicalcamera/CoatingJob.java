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
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.ContainerHelper;

final class CoatingJob extends WorkstationJob {
    static final int OXIDE_COST = 20, TICKS_PER_OXIDE = 180, DURATION = OXIDE_COST * TICKS_PER_OXIDE;
    int remaining;
    final SimpleContainer inventory = new SimpleContainer(CoatingMenu.SLOTS) {
        @Override public void setChanged() {
            super.setChanged();
            CoatingJob.this.setChanged();
        }
        @Override public boolean stillValid(Player player) {
            return level!=null && level.getBlockEntity(worldPosition)==CoatingJob.this
                    && player.distanceToSqr(worldPosition.getX()+.5,worldPosition.getY()+.5,worldPosition.getZ()+.5)<=64;
        }
    };
    final net.minecraft.world.inventory.ContainerData meters=new net.minecraft.world.inventory.ContainerData() {
        public int getCount() { return 1; }
        public int get(int i) { return remaining; }
        public void set(int i,int value) {}
    };
    CoatingJob(BlockPos pos,BlockState state) { super(CoatingBlock.ENTITY,pos,state); }
    private Boolean displayedActive;

    private void updateWindow(boolean active) {
        if (displayedActive != null && displayedActive == active) return;
        var facing=getBlockState().getValue(CoatingBlock.FACING);
        boolean complete=true;
        for (int part=0;part<8;part++) {
            var pos=CoatingBlock.at(worldPosition,facing,part);
            if (!level.hasChunkAt(pos)) { complete=false; continue; }
            var state=level.getBlockState(pos);
            if (state.is(CoatingBlock.BLOCK) && state.getValue(CoatingBlock.PART)==part
                    && state.getValue(CoatingBlock.FACING)==facing && state.getValue(CoatingBlock.ACTIVE)!=active)
                level.setBlock(pos,state.setValue(CoatingBlock.ACTIVE,active),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
        }
        displayedActive = complete ? Boolean.valueOf(active) : null;
    }

    boolean start() {
        if (remaining > 0 || !CoatingMaterials.ready(inventory)) return false;
        inventory.setItem(CoatingMenu.FUEL, new ItemStack(Items.BUCKET));
        remaining = DURATION;
        updateWindow(true);
        setChanged();
        return true;
    }

    boolean stop() {
        if (remaining == 0) return false;
        remaining = 0;
        updateWindow(false);
        setChanged();
        return true;
    }

    void advance() {
        if (remaining == 0) {
            updateWindow(false);
            return;
        }
        remaining--;
        if (remaining % TICKS_PER_OXIDE == 0) inventory.removeItem(CoatingMenu.OXIDE, 1);
        if (remaining == 0) {
            for (int i = 0; i < CoatingMenu.LENSES; i++) {
                ItemStack lens = inventory.getItem(i);
                Item coated = CoatingMaterials.output(lens);
                if (coated != null) inventory.setItem(i, CameraItemData.copyAs(lens,coated));
            }
        }
        updateWindow(remaining > 0);
        setChanged();
    }

    void dropContents() {
        BlockPos pos=worldPosition;
        if (level!=null && !level.isClientSide()) {
            Containers.dropContents(level,pos,inventory);

        }

    }
    @Override protected void saveJob(ValueOutput tag) {
        ContainerHelper.saveAllItems(tag,inventory.getItems());
        tag.putInt("Remaining", remaining);
    }
    @Override protected void loadJob(ValueInput tag) {
        ContainerHelper.loadAllItems(tag,inventory.getItems());
        remaining = CameraMath.clamp(tag.getIntOr("Remaining", 0), 0, DURATION);
        displayedActive = null;
    }
    @Override public BlockPos getScreenOpeningData(ServerPlayer player) { return worldPosition; }
    @Override public Component getDisplayName() { return Component.translatable("block.physical_camera.high_temperature_coater"); }
    @Override public AbstractContainerMenu createMenu(int id,Inventory bag,Player player) { return new CoatingMenu(id,bag,inventory,meters,this); }
    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level != null && !level.isClientSide()) dropContents();
        super.preRemoveSideEffects(pos, state);
    }
}
