package dev.physicalcamera;

import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;

public final class CncMenu extends AbstractContainerMenu {
    static final int INPUT=0, POWER=1, OUT=2, SLOTS=3, WIDTH=304, HEIGHT=231;
    private final CncJob job;
    private final Container contents;
    private final ContainerData clock;

    public CncMenu(int id, Inventory bag, BlockPos pos) {
        this(id, bag, new SimpleContainer(SLOTS), new SimpleContainerData(4),null);
    }

    CncMenu(int id, Inventory bag, Container contents, ContainerData clock,CncJob job) {
        super(CncBlock.MENU, id);
        this.contents = contents;
        this.clock = clock;
        this.job = job;
        addSlot(new Slot(contents,INPUT,139,59) {
            @Override public boolean mayPlace(ItemStack stack) { return stack.is(Items.IRON_BLOCK); }
        });
        addSlot(new Slot(contents,POWER,264,61) {
            @Override public boolean mayPlace(ItemStack stack) { return stack.is(Items.REDSTONE_BLOCK); }
        });
        addSlot(new Slot(contents,OUT,215,59) {
            @Override public boolean mayPlace(ItemStack stack) { return false; }
        });
        for (int i = 0; i < 27; i++) addSlot(new Slot(bag, 9+i, 72+i%9*18, 149+i/9*18));
        for (int i = 0; i < 9; i++) addSlot(new Slot(bag, i, 72+i*18, 207));
        addDataSlots(clock);
    }

    int selected() { return clock.get(0); }
    boolean busy() { return clock.get(1)!=0; }
    int elapsed() { return clock.get(2); }
    int charge() { return clock.get(3); }
    boolean canStart() {
        return !busy() && CncJob.hasStock(getSlot(INPUT).getItem(),selected())
                && (charge()>0 || getSlot(POWER).getItem().is(Items.REDSTONE_BLOCK))
                && CncJob.fits(getSlot(OUT).getItem(),selected());
    }
    @Override public boolean clickMenuButton(Player player,int action) {
        if (job==null || !stillValid(player) || player.isSpectator()) return false;
        return job.handle(action);
    }
    @Override public boolean stillValid(Player player) { return contents.stillValid(player); }
    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = getSlot(index);
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem(), before = stack.copy();
        boolean moved;
        if (index < SLOTS) moved = moveItemStackTo(stack, SLOTS, slots.size(), true);
        else if (stack.is(Items.REDSTONE_BLOCK)) moved=moveItemStackTo(stack,POWER,POWER+1,false);
        else if (stack.is(Items.IRON_BLOCK)) moved=moveItemStackTo(stack,INPUT,INPUT+1,false);
        else moved = index < SLOTS+27 ? moveItemStackTo(stack,SLOTS+27,slots.size(),false)
                                        : moveItemStackTo(stack,SLOTS,SLOTS+27,false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player, stack);
        return before;
    }
}
