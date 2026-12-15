package dev.physicalcamera;

import java.util.function.Predicate;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;

public final class GlassFurnaceMenu extends AbstractContainerMenu {
    public static final int FUEL=8, OUTPUT=9, WIDTH=224, HEIGHT=218;
    static final int FUEL_X=53, FUEL_Y=92, OUTPUT_X=155, OUTPUT_Y=65;
    private final Container furnace;
    private final ContainerData meters;

    public GlassFurnaceMenu(int id,Inventory bag,net.minecraft.core.BlockPos pos) {
        this(id,bag,new net.minecraft.world.SimpleContainer(10),new SimpleContainerData(2));
    }

    GlassFurnaceMenu(int id,Inventory bag,Container inventory,ContainerData meters) {
        this(GlassFurnaceBlock.MENU,id,bag,inventory,meters,stack->stack.is(net.minecraft.world.item.Items.LAVA_BUCKET),GlassCharge::accepts);
    }

    private GlassFurnaceMenu(MenuType<GlassFurnaceMenu> type,int id,Inventory bag,Container furnace,
            ContainerData meters,Predicate<ItemStack> acceptsFuel,Predicate<ItemStack> acceptsCharge) {
        super(type,id);
        checkContainerSize(furnace,10);
        checkContainerDataCount(meters,2);
        this.furnace=furnace;
        this.meters=meters;
        for (int i=0;i<8;i++) addSlot(new Slot(furnace,i,26+i%4*18,35+i/4*18) {
            @Override public boolean mayPlace(ItemStack s) { return acceptsCharge.test(s); }
        });
        addSlot(new Slot(furnace,FUEL,FUEL_X,FUEL_Y) {
            @Override public boolean mayPlace(ItemStack s) { return acceptsFuel.test(s); }
        });
        addSlot(new Slot(furnace,OUTPUT,OUTPUT_X,OUTPUT_Y) {
            @Override public boolean mayPlace(ItemStack s) { return false; }
        });
        for (int i=0;i<27;i++) addSlot(new Slot(bag,9+i,32+i%9*18,138+i/9*18));
        for (int i=0;i<9;i++) addSlot(new Slot(bag,i,32+i*18,196));
        addDataSlots(meters);
    }

    int percent(int meter) { return Math.max(0,Math.min(100,meters.get(meter))); }

    @Override public boolean stillValid(Player player) { return furnace.stillValid(player); }

    @Override public ItemStack quickMoveStack(Player player,int index) {
        if (index<0 || index>=slots.size()) return ItemStack.EMPTY;
        var slot=getSlot(index);
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        var stack=slot.getItem();
        var before=stack.copy();
        boolean moved;
        if (index<10) moved=moveItemStackTo(stack,10,46,true);
        else {
            moved=getSlot(FUEL).mayPlace(stack) && moveItemStackTo(stack,FUEL,FUEL+1,false);
            if (!stack.isEmpty() && getSlot(0).mayPlace(stack)) moved|=moveItemStackTo(stack,0,FUEL,false);
            if (!moved) moved=index<37 ? moveItemStackTo(stack,37,46,false) : moveItemStackTo(stack,10,37,false);
        }
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player,stack);
        return before;
    }
}
