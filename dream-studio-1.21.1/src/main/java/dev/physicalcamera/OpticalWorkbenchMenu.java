package dev.physicalcamera;

import net.minecraft.core.BlockPos;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;

public final class OpticalWorkbenchMenu extends AbstractContainerMenu {
    static final int START=64, INPUTS=12, OUT=INPUTS, OUT_X=267, OUT_Y=109, INPUT_X=222, INPUT_Y=46, BAG_X=72, BAG_Y=149;
    final SimpleContainer machine;
    final BlockPos origin;
    private final OpticalJob job;
    private final ContainerData data;
    private int selected;
    public OpticalWorkbenchMenu(int id,Inventory bag,BlockPos origin) { this(id,bag,origin,null); }
    OpticalWorkbenchMenu(int id,Inventory bag,OpticalJob job) { this(id,bag,job.getBlockPos(),job); }
    private OpticalWorkbenchMenu(int id,Inventory bag,BlockPos pos,OpticalJob job) {
        super(OpticalWorkbench.MENU,id);
        this.job=job;
        origin=pos;
        machine=job==null?new SimpleContainer(INPUTS+1):job.inventory;
        data=job==null?new SimpleContainerData(3):new ContainerData() {
            public int get(int i) {
                if (i==1) return job.remaining;
                if (i==2) return job.total;
                int active=job.activeRecipe();
                return active>=0?active:selected;
            }
            public void set(int i,int v) {}
            public int getCount() { return 3; }
        };
        addDataSlots(data);
        for (int i=0;i<INPUTS;i++) {
            addSlot(new Slot(machine,i,INPUT_X+18*(i%4),INPUT_Y+18*(i/4)) {
                @Override public boolean mayPlace(ItemStack stack) { return recipe().materials().stream().anyMatch(material->stack.is(material.item())); }
            });
        }
        addSlot(new Slot(machine,OUT,OUT_X,OUT_Y) {
            @Override public boolean mayPlace(ItemStack stack) { return false; }
        });
        for (int i=0;i<36;i++) {
            int idx=i<27?i+9:i-27;
            addSlot(new Slot(bag,idx,BAG_X+i%9*18,BAG_Y+(i<27?i/9*18:58)));
        }
    }
    int selection() { return data.get(0); }
    int remaining() { return data.get(1); }
    int total() { return data.get(2); }
    OpticalRecipe recipe() { return OpticalRecipe.all.get(selection()); }
    boolean canStart() { return remaining()==0 && !getSlot(OUT).hasItem() && recipe().supplied(machine); }
    @Override public boolean stillValid(Player player) {
        return job==null || player.level().getBlockEntity(origin)==job && player.distanceToSqr(origin.getX()+0.5,origin.getY()+0.5,origin.getZ()+0.5)<=64;
    }
    @Override public boolean clickMenuButton(Player player,int button) {
        if (job==null || !stillValid(player) || player.isSpectator() || remaining()>0 || getSlot(OUT).hasItem()) return false;
        if (button==START+selection()) return job.start(recipe());
        if (button<0 || button>=OpticalRecipe.all.size()) return false;
        selected=button;
        broadcastChanges();
        return true;
    }
    @Override public ItemStack quickMoveStack(Player player,int index) {
        if (index<0 || index>=slots.size()) return ItemStack.EMPTY;
        var slot=getSlot(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        var stack=slot.getItem();
        var old=stack.copy();
        if (index<=OUT) {
            if (!moveItemStackTo(stack,OUT+1,slots.size(),true)) return ItemStack.EMPTY;
        } else {
            if (!getSlot(0).mayPlace(stack) || !moveItemStackTo(stack,0,INPUTS,false)) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player,stack);
        return old;
    }
}

