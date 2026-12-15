package dev.physicalcamera;

import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;

public final class GrindingMenu extends AbstractContainerMenu {
    static final int INPUT=0, POWER=1, OUTPUT=2, SLOTS=3;
    static final int WIDTH=192, HEIGHT=188;
    private final Container contents;
    private final ContainerData clock;

    public GrindingMenu(int id, Inventory bag, BlockPos pos) {
        this(id, bag, new SimpleContainer(SLOTS), new SimpleContainerData(1));
    }

    GrindingMenu(int id, Inventory bag, Container contents, ContainerData clock) {
        super(GrindingBlock.MENU, id);
        this.contents = contents;
        this.clock = clock;
        addSlot(new Slot(contents, INPUT, 88, 51) {
            @Override public boolean mayPlace(ItemStack stack) { return elapsed()==0 && GrindingMaterials.output(stack)!=null; }
            @Override public boolean mayPickup(Player player) { return elapsed()==0; }
        });
        addSlot(new Slot(contents, POWER, 22, 51) {
            @Override public boolean mayPlace(ItemStack stack) { return stack.is(Items.REDSTONE_TORCH); }
        });
        addSlot(new Slot(contents, OUTPUT, 154, 51) {
            @Override public boolean mayPlace(ItemStack stack) { return false; }
        });
        for (int i = 0; i < 27; i++) addSlot(new Slot(bag, 9+i, 16+i%9*18, 102+i/9*18));
        for (int i = 0; i < 9; i++) addSlot(new Slot(bag, i, 16+i*18, 162));
        addDataSlots(clock);
    }

    int elapsed() { return clock.get(0); }
    @Override public boolean stillValid(Player player) { return contents.stillValid(player); }
    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = getSlot(index);
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem(), before = stack.copy();
        boolean moved;
        if (index < SLOTS) moved = moveItemStackTo(stack, SLOTS, slots.size(), true);
        else if (getSlot(INPUT).mayPlace(stack)) moved = moveItemStackTo(stack, INPUT, INPUT+1, false);
        else if (getSlot(POWER).mayPlace(stack)) moved = moveItemStackTo(stack, POWER, POWER+1, false);
        else moved = index < SLOTS+27 ? moveItemStackTo(stack,SLOTS+27,slots.size(),false)
                                        : moveItemStackTo(stack,SLOTS,SLOTS+27,false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player, stack);
        return before;
    }
}
