package dev.physicalcamera;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.ContainerHelper;

final class OpticalJob extends WorkstationJob {
    final SimpleContainer inventory=new SimpleContainer(OpticalWorkbenchMenu.INPUTS+1) {
        @Override public void setChanged() { super.setChanged(); OpticalJob.this.setChanged(); }
    };
    private final SimpleContainer reserved=new SimpleContainer(OpticalWorkbenchMenu.INPUTS);
    private ItemStack pending=ItemStack.EMPTY;
    int remaining,total;
    OpticalJob(BlockPos pos,BlockState state) {
        super(OpticalWorkbench.ENTITY,pos,state);

    }
    boolean start(OpticalRecipe recipe) {
        if (remaining>0 || !pending.isEmpty() || !inventory.getItem(OpticalWorkbenchMenu.OUT).isEmpty() || !recipe.supplied(inventory)) return false;
        for (var material:recipe.materials()) {
            int owed=material.count();
            for (int slot=0;slot<OpticalWorkbenchMenu.INPUTS && owed>0;slot++) {
                if (!inventory.getItem(slot).is(material.item())) continue;
                var consumed=inventory.removeItem(slot,owed);
                reserved.setItem(slot,consumed);
                owed-=consumed.getCount();
            }
        }
        pending=new ItemStack(recipe.lens());
        remaining=total=recipe.seconds()*20;
        motion(1);
        setChanged();
        return true;
    }
    int activeRecipe() {
        var lens=pending.isEmpty()?inventory.getItem(OpticalWorkbenchMenu.OUT):pending;
        if (!lens.isEmpty()) for (int i=0;i<OpticalRecipe.all.size();i++) if (lens.is(OpticalRecipe.all.get(i).lens())) return i;
        return -1;
    }
    void advance() {
        if (remaining<=0) return;
        remaining--;
        if (remaining==0) {
            inventory.setItem(OpticalWorkbenchMenu.OUT,pending);
            pending=ItemStack.EMPTY;
            reserved.clearContent();
            motion(0);
        } else if ((total-remaining)%4==0) motion(1+((total-remaining)/4)%6);
        setChanged();
    }
    private void motion(int phase) {
        var facing=getBlockState().getValue(OpticalWorkbench.FACING);
        for (int i=2;i<4;i++) {
            var pos=OpticalWorkbench.at(worldPosition,facing,i);
            var s=level.getBlockState(pos);
            if (s.is(OpticalWorkbench.BLOCK) && s.getValue(OpticalWorkbench.PART)==i && s.getValue(OpticalWorkbench.FACING)==facing)
                level.setBlock(pos,s.setValue(OpticalWorkbench.MOTION,phase),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
        }
    }
    void dropContents() {
        BlockPos pos=worldPosition;
        if (level!=null && !level.isClientSide()) {
            Containers.dropContents(level,pos,inventory);
            Containers.dropContents(level,pos,reserved);
        }

    }
    @Override protected void saveJob(ValueOutput tag) {
        ContainerHelper.saveAllItems(tag,inventory.getItems());
        ContainerHelper.saveAllItems(tag.child("Reserved"),reserved.getItems());
        if (!pending.isEmpty()) tag.store("Lens",ItemStack.CODEC,pending);
        tag.putInt("InputSlots",OpticalWorkbenchMenu.INPUTS);
        tag.putInt("Remaining",remaining);
        tag.putInt("Total",total);
    }
    @Override protected void loadJob(ValueInput tag) {
        ContainerHelper.loadAllItems(tag,inventory.getItems());
        if (tag.getIntOr("InputSlots", 8) == 8) {
            // Eight-slot saves kept the completed lens at index 8.
            inventory.setItem(OpticalWorkbenchMenu.OUT,inventory.removeItemNoUpdate(8));
        }
        ContainerHelper.loadAllItems(tag.childOrEmpty("Reserved"),reserved.getItems());
        pending=tag.read("Lens",ItemStack.CODEC).orElse(ItemStack.EMPTY);
        total=Math.max(0,tag.getIntOr("Total", 0));
        remaining=CameraMath.clamp(tag.getIntOr("Remaining", 0),0,total);
    }
    @Override public BlockPos getScreenOpeningData(ServerPlayer player) { return worldPosition; }
    @Override public Component getDisplayName() { return Component.translatable("block.physical_camera.optical_workbench"); }
    @Override public AbstractContainerMenu createMenu(int id,Inventory bag,Player player) { return new OpticalWorkbenchMenu(id,bag,this); }
    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level != null && !level.isClientSide()) dropContents();
        super.preRemoveSideEffects(pos, state);
    }
}

