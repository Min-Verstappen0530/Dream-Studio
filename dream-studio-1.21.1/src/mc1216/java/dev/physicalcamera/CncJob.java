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

final class CncJob extends WorkstationJob {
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
        return CameraItemData.same(output,result) && output.getCount()+result.getCount()<=output.getMaxStackSize();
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
    void dropContents() {
        BlockPos pos=worldPosition;
        if (level!=null && !level.isClientSide()) {
            Containers.dropContents(level,pos,inventory);
            if (busy) {
                Containers.dropItemStack(level,pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,new ItemStack(Items.IRON_BLOCK,cost(selected)));
                busy=false;
            }

        }

    }
    @Override protected void saveJob(ValueOutput tag) {
        ContainerHelper.saveAllItems(tag,inventory.getItems());
        tag.putInt("Selected",selected); tag.putBoolean("Busy",busy);
        tag.putInt("Elapsed",elapsed); tag.putInt("Charge",charge);
    }
    @Override protected void loadJob(ValueInput tag) {
        ContainerHelper.loadAllItems(tag,inventory.getItems());
        selected=CameraMath.clamp(tag.getIntOr("Selected", 0),0,1);
        busy=tag.getBooleanOr("Busy", false);
        elapsed=busy ? CameraMath.clamp(tag.getIntOr("Elapsed", 0),0,duration(selected)-1) : 0;
        charge=CameraMath.clamp(tag.getIntOr("Charge", 0),0,CHARGE_TICKS);
    }
    @Override public BlockPos getScreenOpeningData(ServerPlayer player) { return worldPosition; }
    @Override public Component getDisplayName() { return Component.translatable("block.physical_camera.five_axis_cnc"); }
    @Override public AbstractContainerMenu createMenu(int id,Inventory bag,Player player) { return new CncMenu(id,bag,inventory,meters,this); }
    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level != null && !level.isClientSide()) dropContents();
        super.preRemoveSideEffects(pos, state);
    }
}
