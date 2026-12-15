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

final class CastingJob extends BlockEntity implements ExtendedMenuProvider<BlockPos> {
    static final int HEATED = 40 * 20, POURED = 70 * 20, DURATION = 90 * 20, BUCKET_HEAT = 20000;
    int fuel;
    int elapsed;
    final SimpleContainer inventory = new SimpleContainer(CastingMenu.SLOTS) {
        @Override public void setChanged() {
            super.setChanged();
            CastingJob.this.setChanged();
        }
        @Override public boolean stillValid(Player player) {
            return level!=null && level.getBlockEntity(worldPosition)==CastingJob.this
                    && player.distanceToSqr(worldPosition.getX()+.5,worldPosition.getY()+.5,worldPosition.getZ()+.5)<=64;
        }
    };
    final net.minecraft.world.inventory.ContainerData meters=new net.minecraft.world.inventory.ContainerData() {
        public int getCount() { return 2; }
        public int get(int i) { return i==0 ? elapsed : fuel; }
        public void set(int i,int value) {}
    };
    CastingJob(BlockPos pos,BlockState state) { super(CastingBlock.ENTITY,pos,state); }
    private void display(int stage) {
        if (getBlockState().getValue(CastingBlock.STAGE)==stage) return;
        var facing=getBlockState().getValue(CastingBlock.FACING);
        for (int part=0;part<4;part++) {
            var pos=CastingBlock.at(worldPosition,facing,part);
            var state=level.getBlockState(pos);
            if (state.is(CastingBlock.BLOCK) && state.getValue(CastingBlock.PART)==part && state.getValue(CastingBlock.FACING)==facing)
                level.setBlock(pos,state.setValue(CastingBlock.STAGE,stage),Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }
    static int stage(int elapsed) { return elapsed<HEATED ? 2 : elapsed<POURED ? 3 : 4; }

    void advance() {
        ItemStack tool=inventory.getItem(CastingMenu.MOLD);
        Item material=CastingMaterials.output(inventory.getItem(CastingMenu.INPUT));
        var output=inventory.getItem(CastingMenu.OUTPUT);
        boolean installed=CastingMaterials.usableMold(tool);
        boolean ready=installed && material!=null && (output.isEmpty() ||
                ItemStack.isSameItemSameComponents(output,new ItemStack(material)) && output.getCount()<output.getMaxStackSize());
        if (ready && elapsed<POURED && fuel==0 && inventory.getItem(CastingMenu.POWER).is(Items.LAVA_BUCKET)) {
            inventory.setItem(CastingMenu.POWER,new ItemStack(Items.BUCKET));
            fuel=BUCKET_HEAT;
        }
        boolean running=ready && (elapsed>=POURED || fuel>0);
        if (running) {
            if (++elapsed==DURATION) {
                // All three inventory changes happen in a single server tick, after the output check.
                inventory.removeItem(CastingMenu.INPUT,1);
                if (output.isEmpty()) inventory.setItem(CastingMenu.OUTPUT,new ItemStack(material)); else output.grow(1);
                int damage=tool.getDamageValue()+1;
                if (damage>=100) inventory.removeItem(CastingMenu.MOLD,1);
                else tool.setDamageValue(damage);
                installed=damage<100;
                elapsed=0;
            }
            setChanged();
        }
        display(running && elapsed>0 ? stage(elapsed) : installed ? 1 : 0);
        if (fuel>0) { fuel--; setChanged(); }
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
        out.putInt("Fuel",fuel);
    }
    @Override protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        ContainerHelper.loadAllItems(in,inventory.getItems());
        fuel = Math.clamp(in.getIntOr("Fuel",0),0,BUCKET_HEAT);
        elapsed = Math.clamp(in.getIntOr("Elapsed", 0), 0, DURATION-1);
    }
    @Override public BlockPos getScreenOpeningData(ServerPlayer player) { return worldPosition; }
    @Override public Component getDisplayName() { return Component.translatable("block.physical_camera.lens_casting_station"); }
    @Override public AbstractContainerMenu createMenu(int id,Inventory bag,Player player) { return new CastingMenu(id,bag,inventory,meters); }
}
