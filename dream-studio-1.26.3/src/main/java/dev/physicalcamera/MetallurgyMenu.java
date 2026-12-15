package dev.physicalcamera;

import net.minecraft.core.BlockPos;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;

public final class MetallurgyMenu extends AbstractContainerMenu {
    static final int INPUTS=8, FUEL=8, OUTPUT=9, SLOTS=10;
    static final int WIDTH=224, HEIGHT=218;
    private final Container inventory;
    private final ContainerData data;
    private final MetallurgyJob job;

    public MetallurgyMenu(int id, Inventory bag, BlockPos pos) {
        this(id,bag,new SimpleContainer(SLOTS),new SimpleContainerData(3),null);
    }

    MetallurgyMenu(int id, Inventory bag, Container inventory, ContainerData data, MetallurgyJob job) {
        super(MetallurgyBlock.MENU,id);
        this.inventory=inventory;
        this.data=data;
        this.job=job;
        for (int i=0; i<INPUTS; i++) addSlot(new Slot(inventory,i,23+i%4*18,34+i/4*18) {
            @Override public boolean mayPlace(ItemStack stack) { return MetallurgyCharge.accepts(stack); }
        });
        addSlot(new Slot(inventory,FUEL,50,91) {
            @Override public boolean mayPlace(ItemStack stack) { return stack.is(Items.LAVA_BUCKET); }
            @Override public int getMaxStackSize() { return 1; }
        });
        addSlot(new Slot(inventory,OUTPUT,173,46) {
            @Override public boolean mayPlace(ItemStack stack) { return false; }
        });
        for (int i=0;i<27;i++) addSlot(new Slot(bag,9+i,32+i%9*18,138+i/9*18));
        for (int i=0;i<9;i++) addSlot(new Slot(bag,i,32+i*18,196));
        addDataSlots(data);
    }
    int tank() { return data.get(0); }
    int fuel() { return data.get(1); }
    int elapsed() { return data.get(2); }
    @Override public boolean stillValid(Player player) { return inventory.stillValid(player); }
    @Override public void clicked(int index, int button, ContainerInput action, Player player) {
        if (action == ContainerInput.PICKUP && button == 1 && index >= SLOTS && index < slots.size()) {
            Slot slot = getSlot(index);
            if (MetallurgyCharge.isHarming(slot.getItem())) {
                if (job != null && !player.isSpectator() && stillValid(player) && slot.mayPickup(player))
                    job.pourFrom(slot, player);
                return;
            }
        }
        super.clicked(index,button,action,player);
    }
    @Override public ItemStack quickMoveStack(Player player,int index) {
        if (index<0 || index>=slots.size()) return ItemStack.EMPTY;
        Slot slot=getSlot(index);
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack stack=slot.getItem(), before=stack.copy();
        boolean moved;
        if (index<SLOTS) moved=moveItemStackTo(stack,SLOTS,slots.size(),true);
        else if (MetallurgyCharge.accepts(stack)) moved=moveItemStackTo(stack,0,INPUTS,false);
        else if (getSlot(FUEL).mayPlace(stack)) moved=moveItemStackTo(stack,FUEL,FUEL+1,false);
        else moved=index<SLOTS+27 ? moveItemStackTo(stack,SLOTS+27,slots.size(),false)
                                  : moveItemStackTo(stack,SLOTS,SLOTS+27,false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player,stack);
        return before;
    }
}
