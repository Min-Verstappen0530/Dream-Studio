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

final class GlassFurnaceJob extends BlockEntity implements ExtendedMenuProvider<BlockPos> {
    static final int BURN_TICKS=20000;
    int fuel,elapsed;
    private String active="";
    private boolean dirty=true;
    private GlassCharge charge;
    final SimpleContainer inventory=new SimpleContainer(10) {
        @Override public void setChanged() {
            super.setChanged();
            dirty=true;
            GlassFurnaceJob.this.setChanged();
        }
        @Override public boolean stillValid(Player player) {
            return level!=null && level.getBlockEntity(worldPosition)==GlassFurnaceJob.this
                    && player.distanceToSqr(worldPosition.getX()+.5,worldPosition.getY()+.5,worldPosition.getZ()+.5)<=64;
        }
    };
    final net.minecraft.world.inventory.ContainerData meters=new net.minecraft.world.inventory.ContainerData() {
        public int getCount() { return 2; }
        public int get(int i) { if (i==0) return (fuel*100+BURN_TICKS-1)/BURN_TICKS;
            return charge==null ? 0 : elapsed*100/charge.durationTicks(); }
        public void set(int i,int value) {}
    };
    GlassFurnaceJob(BlockPos pos,BlockState state) { super(GlassFurnaceBlock.ENTITY,pos,state); }
    private int displayedHeat=-1;

    private void updateHeat(int heat) {
        if (heat==displayedHeat) return;
        var facing=getBlockState().getValue(GlassFurnaceBlock.FACING);
        boolean complete=true;
        for (int part=0;part<4;part++) {
            var pos=GlassFurnaceBlock.at(worldPosition,facing,part);
            if (!level.hasChunkAt(pos)) { complete=false; continue; }
            var state=level.getBlockState(pos);
            if (state.is(GlassFurnaceBlock.BLOCK) && state.getValue(GlassFurnaceBlock.PART)==part
                    && state.getValue(GlassFurnaceBlock.FACING)==facing && state.getValue(GlassFurnaceBlock.HEAT)!=heat)
                level.setBlock(pos,state.setValue(GlassFurnaceBlock.HEAT,heat),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
        }
        displayedHeat=complete ? heat : -1;
    }

    void advance() {
        if (dirty) {
            charge=GlassCharge.match(inventory);
            elapsed=charge==null ? 0 : Math.clamp(elapsed,0,charge.durationTicks()-1);
            dirty=false;
        }
        String next=charge==null?"":charge.id();
        if (!next.equals(active)) { elapsed=0; active=next; setChanged(); }
        var output=inventory.getItem(GlassFurnaceMenu.OUTPUT);
        boolean room=charge!=null && (output.isEmpty() ||
                output.is(charge.product()) && output.getCount()<output.getMaxStackSize());
        if (room && fuel==0 && inventory.getItem(GlassFurnaceMenu.FUEL).is(Items.LAVA_BUCKET)) {
            inventory.setItem(GlassFurnaceMenu.FUEL,new ItemStack(Items.BUCKET));
            fuel=BURN_TICKS;
        }
        updateHeat(fuel==0 ? 0 : room ? 2 : 1);
        if (fuel==0) return;
        fuel--;
        if (room && ++elapsed>=charge.durationTicks()) {
            charge.finish(inventory);
            elapsed=0;
        }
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
        out.putInt("Fuel",fuel); out.putInt("Elapsed",elapsed); out.putString("Batch",active);
    }
    @Override protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        ContainerHelper.loadAllItems(in,inventory.getItems());
        fuel=Math.clamp(in.getIntOr("Fuel",0),0,BURN_TICKS); elapsed=Math.max(0,in.getIntOr("Elapsed",0)); active=in.getStringOr("Batch",""); dirty=true;
    }
    @Override public BlockPos getScreenOpeningData(ServerPlayer player) { return worldPosition; }
    @Override public Component getDisplayName() { return Component.translatable("block.physical_camera.optical_glass_furnace"); }
    @Override public AbstractContainerMenu createMenu(int id,Inventory bag,Player player) { return new GlassFurnaceMenu(id,bag,inventory,meters); }
}

