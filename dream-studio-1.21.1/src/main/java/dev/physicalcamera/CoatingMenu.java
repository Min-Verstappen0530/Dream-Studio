package dev.physicalcamera;

import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;

public final class CoatingMenu extends AbstractContainerMenu {
    static final int LENSES = 6, OXIDE = 6, FUEL = 7, SLOTS = 8;
    static final int WIDTH = 224, HEIGHT = 238, START = 0, STOP = 1;
    static final int[][] RING = {{62,30},{95,49},{95,87},{62,106},{29,87},{29,49}};
    static final int OXIDE_X = 62, OXIDE_Y = 68, FUEL_X = 165, FUEL_Y = 37;
    private final Container contents;
    private final ContainerData clock;
    private final CoatingJob job;

    public CoatingMenu(int id, Inventory bag, BlockPos pos) {
        this(id, bag, new SimpleContainer(SLOTS), new SimpleContainerData(1), null);
    }

    CoatingMenu(int id, Inventory bag, Container contents, ContainerData clock, CoatingJob job) {
        super(CoatingBlock.MENU, id);
        this.contents = contents;
        this.clock = clock;
        this.job = job;
        for (int i = 0; i < LENSES; i++) addSlot(new MachineSlot(i, RING[i][0], RING[i][1]));
        addSlot(new MachineSlot(OXIDE, OXIDE_X, OXIDE_Y));
        addSlot(new MachineSlot(FUEL, FUEL_X, FUEL_Y));
        for (int i = 0; i < 27; i++) addSlot(new Slot(bag, 9+i, 32+i%9*18, 152+i/9*18));
        for (int i = 0; i < 9; i++) addSlot(new Slot(bag, i, 32+i*18, 210));
        addDataSlots(clock);
    }

    private final class MachineSlot extends Slot {
        private final int index;
        MachineSlot(int index, int x, int y) {
            super(contents, index, x, y);
            this.index = index;
        }
        @Override public boolean mayPlace(ItemStack stack) {
            if (running()) return false;
            if (index == OXIDE) return stack.is(CoatingMaterials.oxide);
            if (index == FUEL) return stack.is(Items.LAVA_BUCKET);
            return CoatingMaterials.output(stack) != null;
        }
        @Override public int getMaxStackSize() { return index == OXIDE ? 64 : 1; }
        @Override public boolean mayPickup(Player player) { return !running() || index == FUEL; }
    }

    int remaining() { return clock.get(0); }
    boolean running() { return remaining() > 0; }
    int lensCount() {
        int count = 0;
        for (int i = 0; i < LENSES; i++) if (!contents.getItem(i).isEmpty()) count++;
        return count;
    }
    boolean canStart() { return !running() && CoatingMaterials.ready(contents); }

    @Override public boolean clickMenuButton(Player player, int action) {
        if (job == null || !stillValid(player) || player.isSpectator()) return false;
        if (action == START) return job.start();
        if (action == STOP) return job.stop();
        return false;
    }
    @Override public boolean stillValid(Player player) { return contents.stillValid(player); }
    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = getSlot(index);
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem(), before = stack.copy();
        boolean moved;
        if (index < SLOTS) moved = moveItemStackTo(stack, SLOTS, slots.size(), true);
        else if (getSlot(OXIDE).mayPlace(stack)) moved = moveItemStackTo(stack, OXIDE, OXIDE+1, false);
        else if (getSlot(FUEL).mayPlace(stack)) moved = moveItemStackTo(stack, FUEL, FUEL+1, false);
        else if (getSlot(0).mayPlace(stack)) {
            moved = false;
            for (int i = 0; i < LENSES && !stack.isEmpty(); i++) {
                if (!getSlot(i).hasItem()) moved |= moveItemStackTo(stack, i, i+1, false);
            }
        } else moved = index < SLOTS+27 ? moveItemStackTo(stack,SLOTS+27,slots.size(),false)
                                        : moveItemStackTo(stack,SLOTS,SLOTS+27,false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player, stack);
        return before;
    }
}
