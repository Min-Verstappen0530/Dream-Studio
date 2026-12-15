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

final class MetallurgyJob extends BlockEntity implements ExtendedMenuProvider<BlockPos> {
    static final int DURATION = 100 * 20, BURN_TICKS = 20000;
    // Tank units are fifths of a bottle. A batch consumes exactly six units.
    static final int BOTTLE = 5, CAPACITY = 6 * BOTTLE, COST = 6;
    int tank, fuel;
    int elapsed;
    final SimpleContainer inventory = new SimpleContainer(MetallurgyMenu.SLOTS) {
        @Override public void setChanged() {
            super.setChanged();
            MetallurgyJob.this.setChanged();
        }
        @Override public boolean stillValid(Player player) {
            return level!=null && level.getBlockEntity(worldPosition)==MetallurgyJob.this
                    && player.distanceToSqr(worldPosition.getX()+.5,worldPosition.getY()+.5,worldPosition.getZ()+.5)<=64;
        }
    };
    final net.minecraft.world.inventory.ContainerData meters=new net.minecraft.world.inventory.ContainerData() {
        public int getCount() { return 3; }
        public int get(int i) { return switch (i) { case 0 -> tank; case 1 -> fuel; default -> elapsed; }; }
        public void set(int i,int value) {}
    };
    MetallurgyJob(BlockPos pos,BlockState state) { super(MetallurgyBlock.ENTITY,pos,state); }
    void pourFrom(net.minecraft.world.inventory.Slot slot, Player player) {
        ItemStack potion = slot.getItem();
        if (tank >= CAPACITY || !MetallurgyCharge.isHarming(potion)) return;
        ItemStack empty = new ItemStack(Items.GLASS_BOTTLE);
        if (potion.getCount() == 1) slot.setByPlayer(empty);
        else {
            if (!player.getInventory().add(empty)) return;
            slot.remove(1);
        }
        tank = Math.min(CAPACITY, tank + BOTTLE);
        setChanged();
    }

    private int hingeTicks;
    private void moveLid(boolean heating) {
        BlockState state = getBlockState();
        int position = state.getValue(MetallurgyBlock.LID);
        int target = heating ? 2 : 0;
        if (position == target) {
            hingeTicks = 0;
            return;
        }
        if (position == 1 && ++hingeTicks < 4) return;
        hingeTicks = 0;
        level.setBlock(worldPosition,state.setValue(MetallurgyBlock.LID,position + Integer.signum(target-position)),
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    void advance() {
        ItemStack output = inventory.getItem(MetallurgyMenu.OUTPUT);
        boolean canBurn = fuel > 0 || inventory.getItem(MetallurgyMenu.FUEL).is(Items.LAVA_BUCKET);
        boolean run = canBurn && (elapsed>0 || tank>=COST && MetallurgyCharge.available(inventory))
                && MetallurgyCharge.hasOutputSpace(output);
        if (run) {
            if (fuel == 0) {
                inventory.setItem(MetallurgyMenu.FUEL,new ItemStack(Items.BUCKET));
                fuel = BURN_TICKS;
            }
            if (elapsed == 0) {
                MetallurgyCharge.consume(inventory);
                tank -= COST;
            }
            if (++elapsed == DURATION) {
                if (output.isEmpty()) inventory.setItem(MetallurgyMenu.OUTPUT,
                        new ItemStack(CoatingMaterials.oxide,MetallurgyCharge.YIELD));
                else output.grow(MetallurgyCharge.YIELD);
                elapsed = 0;
            }
        }
        moveLid(run && elapsed > 0);
        if (fuel > 0) {
            fuel--;
            setChanged();
        }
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
        out.putInt("Tank",tank);
        out.putInt("Fuel",fuel);
    }
    @Override protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        ContainerHelper.loadAllItems(in,inventory.getItems());
        tank = Math.clamp(in.getIntOr("Tank",0),0,CAPACITY);
        fuel = Math.clamp(in.getIntOr("Fuel",0),0,BURN_TICKS);
        elapsed = Math.clamp(in.getIntOr("Elapsed", 0), 0, DURATION-1);
    }
    @Override public BlockPos getScreenOpeningData(ServerPlayer player) { return worldPosition; }
    @Override public Component getDisplayName() { return Component.translatable("block.physical_camera.metallurgy_furnace"); }
    @Override public AbstractContainerMenu createMenu(int id,Inventory bag,Player player) { return new MetallurgyMenu(id,bag,inventory,meters,this); }
}
