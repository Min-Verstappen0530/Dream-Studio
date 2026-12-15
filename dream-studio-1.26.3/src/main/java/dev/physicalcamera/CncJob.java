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

final class CncJob extends BlockEntity implements ExtendedMenuProvider<BlockPos> {
    static final int CHARGE_TICKS=20000;
    static final int COMPONENTS=0, MOLD=1, PRODUCT_COUNT=2, START=64;
    int selected,elapsed,charge;
    boolean busy;
    private int lastFrame=-1;
    final SimpleContainer inventory = new SimpleContainer(CncMenu.SLOTS) {
        @Override public void setChanged() {
            super.setChanged();
            CncJob.this.setChanged();
        }
        @Override public boolean stillValid(Player player) {
            return level!=null && level.getBlockEntity(worldPosition)==CncJob.this
                    && player.distanceToSqr(worldPosition.getX()+.5,worldPosition.getY()+.5,worldPosition.getZ()+.5)<=64;
        }
    };
    final net.minecraft.world.inventory.ContainerData meters=new net.minecraft.world.inventory.ContainerData() {
        public int getCount() { return 4; }
        public int get(int i) {
            return switch(i) { case 0 -> selected; case 1 -> busy ? 1 : 0; case 2 -> elapsed; default -> charge; };
        }
        public void set(int i,int value) {}
    };
    CncJob(BlockPos pos,BlockState state) { super(CncBlock.ENTITY,pos,state); }
    static int cost(int product) { return product==MOLD ? 8 : 1; }
    static boolean hasStock(ItemStack stock,int product) {
        return stock.is(Items.IRON_BLOCK) && stock.getCount()>=cost(product);
    }
    static int duration(int product) { return product==MOLD ? 2400 : 1200; }
    static ItemStack result(int product) {
        return product==MOLD ? new ItemStack(CastingMaterials.mold) : new ItemStack(OpticalMaterials.STRUCTURAL,4);
    }
    static boolean fits(ItemStack output,int product) {
        if (output.isEmpty()) return true;
        ItemStack result=result(product);
        return ItemStack.isSameItemSameComponents(output,result) && output.getCount()+result.getCount()<=output.getMaxStackSize();
    }
    boolean handle(int action) {
        if (busy) return false;
        if (action==COMPONENTS || action==MOLD) {
            selected=action;setChanged();return true;
        }
        if (action!=START+selected || !hasStock(inventory.getItem(CncMenu.INPUT),selected)
                || !fits(inventory.getItem(CncMenu.OUT),selected)
                || charge==0 && !inventory.getItem(CncMenu.POWER).is(Items.REDSTONE_BLOCK)) return false;
        if (charge==0) recharge();
        inventory.removeItem(CncMenu.INPUT,cost(selected));
        busy=true;elapsed=0;setChanged();return true;
    }
    private void recharge() {
        inventory.removeItem(CncMenu.POWER,1);
        charge=CHARGE_TICKS;
    }
    private void display(int frame) {
        if (lastFrame==frame) return;
        var facing=getBlockState().getValue(CncBlock.FACING);
        for (int part=0;part<8;part++) {
            var pos=CncBlock.at(worldPosition,facing,part);
            var state=level.getBlockState(pos);
            if (state.is(CncBlock.BLOCK) && state.getValue(CncBlock.FACING)==facing
                    && state.getValue(CncBlock.PART)==part && state.getValue(CncBlock.FRAME)!=frame)
                level.setBlock(pos,state.setValue(CncBlock.FRAME,frame),Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        lastFrame=frame;
    }
    void advance() {
        if (busy && fits(inventory.getItem(CncMenu.OUT),selected)) {
            if (charge==0 && inventory.getItem(CncMenu.POWER).is(Items.REDSTONE_BLOCK)) recharge();
            if (charge>0 && ++elapsed==duration(selected)) {
                ItemStack output=inventory.getItem(CncMenu.OUT), result=result(selected);
                if (output.isEmpty()) inventory.setItem(CncMenu.OUT,result);
                else output.grow(result.getCount());
                busy=false;elapsed=0;
            }
        }
        display(busy ? 1+(elapsed/5)%12 : 0);
        if (charge>0) { charge--;setChanged(); }
    }
    @Override public void preRemoveSideEffects(BlockPos pos,BlockState state) {
        if (level!=null && !level.isClientSide()) {
            Containers.dropContents(level,pos,inventory);
            if (busy) {
                Containers.dropItemStack(level,pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,new ItemStack(Items.IRON_BLOCK,cost(selected)));
                busy=false;
            }

        }
        super.preRemoveSideEffects(pos,state);
    }
    @Override protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        ContainerHelper.saveAllItems(out,inventory.getItems());
        out.putInt("Selected",selected); out.putBoolean("Busy",busy);
        out.putInt("Elapsed",elapsed); out.putInt("Charge",charge);
    }
    @Override protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        ContainerHelper.loadAllItems(in,inventory.getItems());
        selected=Math.clamp(in.getIntOr("Selected",0),0,1);
        busy=in.getBooleanOr("Busy",false);
        elapsed=busy ? Math.clamp(in.getIntOr("Elapsed",0),0,duration(selected)-1) : 0;
        charge=Math.clamp(in.getIntOr("Charge",0),0,CHARGE_TICKS);
    }
    @Override public BlockPos getScreenOpeningData(ServerPlayer player) { return worldPosition; }
    @Override public Component getDisplayName() { return Component.translatable("block.physical_camera.five_axis_cnc"); }
    @Override public AbstractContainerMenu createMenu(int id,Inventory bag,Player player) { return new CncMenu(id,bag,inventory,meters,this); }
}
