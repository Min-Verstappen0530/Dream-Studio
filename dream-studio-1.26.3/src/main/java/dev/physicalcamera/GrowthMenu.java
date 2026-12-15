package dev.physicalcamera;

import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;

public final class GrowthMenu extends AbstractContainerMenu {
    static final int INPUTS=8, FUEL=8, OUT=9, SLOTS=10, WIDTH=224, HEIGHT=238;
    private final Container contents;
    private final ContainerData clock;

    public GrowthMenu(int id, Inventory bag, BlockPos pos) {
        this(id, bag, new SimpleContainer(SLOTS), new SimpleContainerData(9));
    }

    GrowthMenu(int id, Inventory bag, Container contents, ContainerData clock) {
        super(GrowthBlock.MENU, id);
        this.contents = contents;
        this.clock = clock;
        for (int i=0;i<INPUTS;i++) {
            addSlot(new Slot(contents,GrowthJob.feedSlot(i),36+(i%4)*18,76+(i/4)*18) {
                @Override public boolean mayPlace(ItemStack stack) { return GrowthJob.materialIndex(stack)>=0; }
            });
        }
        addSlot(new Slot(contents,GrowthJob.FUEL_SLOT,57,119) {
            @Override public boolean mayPlace(ItemStack stack) { return stack.is(Items.LAVA_BUCKET); }
        });
        addSlot(new Slot(contents,GrowthJob.OUTPUT_SLOT,169,62) {
            @Override public boolean mayPlace(ItemStack stack) { return false; }
        });
        for (int i = 0; i < 27; i++) addSlot(new Slot(bag, 9+i, 32+i%9*18, 152+i/9*18));
        for (int i = 0; i < 9; i++) addSlot(new Slot(bag, i, 32+i*18, 210));
        addDataSlots(clock);
    }

    int bath(int i) { return clock.get(i); }
    int fuel() { return clock.get(3); }
    int program() { return clock.get(4); }
    int progress() { return clock.get(5); }
    int ticks() { return clock.get(6); }
    int eject() { return clock.get(8); }
    int preview() { return clock.get(7); }
    boolean enough(int type) { return GrowthJob.hasBatch(type,bath(0),bath(1),bath(2)); }
    @Override public boolean stillValid(Player player) { return contents.stillValid(player); }
    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = getSlot(index);
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem(), before = stack.copy();
        boolean moved;
        if (index < SLOTS) moved = moveItemStackTo(stack, SLOTS, slots.size(), true);
        else if (stack.is(Items.LAVA_BUCKET)) moved=moveItemStackTo(stack,FUEL,FUEL+1,false);
        else if (GrowthJob.materialIndex(stack)>=0) moved=moveItemStackTo(stack,0,INPUTS,false);
        else moved = index < SLOTS+27 ? moveItemStackTo(stack,SLOTS+27,slots.size(),false)
                                        : moveItemStackTo(stack,SLOTS,SLOTS+27,false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player, stack);
        return before;
    }
}
