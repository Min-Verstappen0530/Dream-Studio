package dev.physicalcamera;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;

public final class ElectronicsMenu extends AbstractContainerMenu {
    private final ContainerLevelAccess access;
    private final net.minecraft.world.level.block.Block station;
    private final net.minecraft.world.item.crafting.RecipeType<ElectronicsRecipe> recipeType;
    final CraftingContainer grid=new TransientCraftingContainer(this,3,3);
    private final ResultContainer result=new ResultContainer();
    private final int[] costs=new int[9];
    private boolean consuming;
    public ElectronicsMenu(int id,Inventory bag) { this(id,bag,ContainerLevelAccess.NULL); }
    ElectronicsMenu(int id,Inventory bag,ContainerLevelAccess access) {
        this(id,bag,access,ElectronicsBlock.BLOCK,ElectronicsRecipe.TYPE);
    }
    ElectronicsMenu(int id,Inventory bag,ContainerLevelAccess access,net.minecraft.world.level.block.Block station,
                    net.minecraft.world.item.crafting.RecipeType<ElectronicsRecipe> recipeType) {
        super(ElectronicsBlock.MENU,id);
        this.station=station;
        this.recipeType=recipeType;
        this.access=access;
        addSlot(new ResultSlot(bag.player,grid,result,0,124,35) {
            @Override public void onTake(Player player,ItemStack stack) {
                checkTakeAchievements(stack);
                consuming=true;
                try {
                    for(int i=0;i<9;i++) if(costs[i]>0) grid.removeItem(i,costs[i]);
                } finally { consuming=false; }
                slotsChanged(grid);
            }
        });
        for(int i=0;i<9;i++) addSlot(new Slot(grid,i,30+i%3*18,17+i/3*18));
        for(int i=0;i<27;i++) addSlot(new Slot(bag,9+i,8+i%9*18,84+i/9*18));
        for(int i=0;i<9;i++) addSlot(new Slot(bag,i,8+i*18,142));
        for(int i=0;i<9;i++) addDataSlot(DataSlot.shared(costs,i));
    }
    @Override public void slotsChanged(Container changed) {
        if(consuming) return;
        access.execute((level,pos)->{
            if(level instanceof ServerLevel server) {
                var positioned=grid.asPositionedCraftInput();
                var input=positioned.input();
                var found=server.getServer().getRecipeManager().getRecipeFor(recipeType,input,server);
                java.util.Arrays.fill(costs,0);
                found.ifPresent(recipe->recipe.value().writeCosts(positioned,costs));
                result.setRecipeUsed(found.orElse(null));
                result.setItem(0,found.map(r->r.value().assemble(input,server.registryAccess())).orElse(ItemStack.EMPTY));
                broadcastChanges();
            }
        });
    }
    @Override public boolean stillValid(Player player) { return stillValid(access,player,station); }
    @Override public void removed(Player player) {
        super.removed(player);
        access.execute((level,pos)->clearContainer(player,grid));
    }
    @Override public boolean canTakeItemForPickAll(ItemStack stack,Slot slot) { return slot.container!=result && super.canTakeItemForPickAll(stack,slot); }
    @Override public ItemStack quickMoveStack(Player player,int index) {
        if(index<0 || index>=slots.size()) return ItemStack.EMPTY;
        var slot=getSlot(index);
        if(!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack stack=slot.getItem(),before=stack.copy();
        if(index==0) {
            int capacity=0;
            for(int i=10;i<46 && capacity<stack.getCount();i++) {
                var target=getSlot(i);
                if(!target.hasItem() || CameraItemData.same(target.getItem(),stack))
                    capacity+=target.getMaxStackSize(stack)-target.getItem().getCount();
            }
            if(capacity<stack.getCount() || !moveItemStackTo(stack,10,46,true)) return ItemStack.EMPTY;
            slot.onQuickCraft(stack,before);
            slot.setByPlayer(ItemStack.EMPTY);
            slot.onTake(player,before);
        } else {
            boolean moved=index<10 ? moveItemStackTo(stack,10,46,false) : moveItemStackTo(stack,1,10,false);
            if(!moved && index>=10) moved=index<37 ? moveItemStackTo(stack,37,46,false) : moveItemStackTo(stack,10,37,false);
            if(!moved) return ItemStack.EMPTY;
            if(stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY); else slot.setChanged();
            slot.onTake(player,stack);
        }
        return before;
    }
}
