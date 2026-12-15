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

final class GrowthJob extends WorkstationJob {
    static final int INTERVAL=100, BUCKET_HEAT=20000, CAPACITY=1600;
    static final int SAND=0, QUARTZ=1, DUST=2;
    final int[] bath=new int[3];
    int fuel, recipe, progress, ticks, eject;
    final SimpleContainer inventory = new SimpleContainer(GrowthMenu.SLOTS) {
        @Override public void setChanged() {
            super.setChanged();
            GrowthJob.this.setChanged();
        }
        @Override public boolean stillValid(Player player) {
            return level!=null && level.getBlockEntity(worldPosition)==GrowthJob.this
                    && player.distanceToSqr(worldPosition.getX()+.5,worldPosition.getY()+.5,worldPosition.getZ()+.5)<=64;
        }
    };
    final net.minecraft.world.inventory.ContainerData meters=new net.minecraft.world.inventory.ContainerData() {
        public int getCount() { return 9; }
        public int get(int i) { return switch(i) {
                case 0,1,2 -> available(i); case 3 -> fuel; case 4 -> recipe; case 5 -> progress;
                case 6 -> ticks; case 7 -> recipe!=0 ? recipe : nextRecipe(); default -> eject;
            }; }
        public void set(int i,int value) {}
    };
    GrowthJob(BlockPos pos,BlockState state) { super(GrowthBlock.ENTITY,pos,state); }
    private void display(int stage) {
        boolean hot=fuel>0 && stage>0;
        if (getBlockState().getValue(GrowthBlock.STAGE)==stage && getBlockState().getValue(GrowthBlock.HOT)==hot) return;
        var facing=getBlockState().getValue(GrowthBlock.FACING);
        for (int part=0;part<6;part++) {
            var pos=GrowthBlock.at(worldPosition,facing,part);
            var state=level.getBlockState(pos);
            if (state.is(GrowthBlock.BLOCK) && state.getValue(GrowthBlock.PART)==part && state.getValue(GrowthBlock.FACING)==facing)
                level.setBlock(pos,state.setValue(GrowthBlock.STAGE,stage).setValue(GrowthBlock.HOT,hot),Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }
    static Item feed(int index) {
        return switch(index) { case SAND -> Items.SAND; case QUARTZ -> Items.QUARTZ; default -> Items.GLOWSTONE_DUST; };
    }
    // Keep persisted slots 0..4 compatible with the original furnace.
    static final int FUEL_SLOT=3, OUTPUT_SLOT=4;
    static int feedSlot(int cell) { return cell<3 ? cell : cell+2; }
    static int materialIndex(ItemStack stack) {
        if (stack.is(Items.SAND)) return SAND;
        if (stack.is(Items.QUARTZ)) return QUARTZ;
        if (stack.is(Items.GLOWSTONE_DUST)) return DUST;
        return -1;
    }
    static final int SAND_COST=5, QUARTZ_COST=1, DUST_COST=16;
    static boolean hasBatch(int type,int sand,int quartz,int dust) {
        return type==1 ? sand>=SAND_COST && quartz>=QUARTZ_COST : dust>=DUST_COST;
    }
    static Item product(int type) { return type==1 ? GlassMaterials.QUARTZ : GrindingMaterials.crystal; }
    int available(int material) {
        int total=bath[material];
        for (int cell=0;cell<GrowthMenu.INPUTS;cell++) {
            ItemStack stack=inventory.getItem(feedSlot(cell));
            if (materialIndex(stack)==material) total+=stack.getCount();
        }
        return total;
    }
    boolean enough(int type) {
        return type==1 ? available(SAND)>=SAND_COST && available(QUARTZ)>=QUARTZ_COST
                       : available(DUST)>=DUST_COST;
    }
    int nextRecipe() {
        boolean quartz=enough(1), fluoride=enough(2);
        if (!quartz || !fluoride) return quartz ? 1 : fluoride ? 2 : 0;
        for (int cell=0;cell<GrowthMenu.INPUTS;cell++) {
            int material=materialIndex(inventory.getItem(feedSlot(cell)));
            if (material>=0) return material==DUST ? 2 : 1;
        }
        // An older save can hold both recipes entirely in its shared melt reservoir.
        return 1;
    }
    private void melt(int material,int cost) {
        for (int cell=0;cell<GrowthMenu.INPUTS && bath[material]<cost;cell++) {
            int slot=feedSlot(cell);
            if (materialIndex(inventory.getItem(slot))==material)
                bath[material]+=inventory.removeItem(slot,cost-bath[material]).getCount();
        }
    }
    static boolean hasSpace(ItemStack out,int type) {
        return out.isEmpty() || CameraItemData.same(out,new ItemStack(product(type))) && out.getCount()<out.getMaxStackSize();
    }
    void advance() {
        if (recipe==0 && progress==100) {
            if (inventory.getItem(OUTPUT_SLOT).isEmpty()) { progress=eject=0; setChanged(); }
            else if (eject>0) { eject--; setChanged(); }
        }
        if (recipe != 0 && !enough(recipe)) {
            int alternate = recipe == 1 ? 2 : 1;
            if (enough(alternate) && hasSpace(inventory.getItem(OUTPUT_SLOT),alternate)) {
                recipe = alternate;
                progress = 0;
                ticks = 0;
                setChanged();
            }
        }
        int next=recipe!=0 ? recipe : nextRecipe();
        boolean ready=next!=0 && eject==0 && (recipe==0 || enough(next))
                && hasSpace(inventory.getItem(OUTPUT_SLOT),next);
        if (fuel==0 && ready && inventory.getItem(FUEL_SLOT).is(Items.LAVA_BUCKET)) {
            inventory.setItem(FUEL_SLOT,new ItemStack(Items.BUCKET)); fuel=BUCKET_HEAT;
        }
        if (fuel>0) {
            if (ready) {
                if (recipe==0) { recipe=next;progress=ticks=0; }
                if (recipe==1) { melt(SAND,SAND_COST); melt(QUARTZ,QUARTZ_COST); }
                else melt(DUST,DUST_COST);
            }
            if (ready && ++ticks==INTERVAL) {
                ticks=0;
                if (recipe==1) { bath[SAND]-=SAND_COST; bath[QUARTZ]-=QUARTZ_COST; }
                else bath[DUST]-=DUST_COST;
                progress+=recipe==1 ? 10+level.getRandom().nextInt(21) : 1+level.getRandom().nextInt(5);
                if (progress>=100) {
                    var result=inventory.getItem(OUTPUT_SLOT);
                    if (result.isEmpty()) inventory.setItem(OUTPUT_SLOT,new ItemStack(product(recipe)));
                    else result.grow(1);
                    recipe=0;progress=100;eject=16;
                }
            }
            fuel--;setChanged();
        }
        int stage=recipe!=0 ? 2+(recipe-1)*8+Math.min(7,progress*8/100)
                : eject>0 ? (inventory.getItem(OUTPUT_SLOT).is(GlassMaterials.QUARTZ) ? 18 : 19) : bath[0]+bath[1]+bath[2]>0 ? 1 : 0;
        display(stage);
    }
    private void returnMelt(BlockPos pos) {
        for(int i=0;i<3;i++) {
            while(bath[i]>0) {
                int count=Math.min(64,bath[i]);
                Containers.dropItemStack(level,pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,new ItemStack(feed(i),count));
                bath[i]-=count;
            }
        }
    }

    void dropContents() {
        BlockPos pos=worldPosition;
        if (level!=null && !level.isClientSide()) {
            Containers.dropContents(level,pos,inventory);
            returnMelt(pos);

        }

    }
    @Override protected void saveJob(ValueOutput tag) {
        ContainerHelper.saveAllItems(tag,inventory.getItems());
        for(int i=0;i<3;i++) tag.putInt("Melt"+i,bath[i]);
        tag.putInt("Program",recipe); tag.putInt("Progress",progress);
        tag.putInt("Eject",eject); tag.putInt("Interval",ticks);
        tag.putInt("Fuel",fuel);
    }
    @Override protected void loadJob(ValueInput tag) {
        ContainerHelper.loadAllItems(tag,inventory.getItems());
        fuel = CameraMath.clamp(tag.getIntOr("Fuel", 0),0,BUCKET_HEAT);
        for(int i=0;i<3;i++) bath[i]=CameraMath.clamp(tag.getIntOr("Melt"+i, 0),0,CAPACITY);
        recipe=CameraMath.clamp(tag.getIntOr("Program", 0),0,2);
        progress=CameraMath.clamp(tag.getIntOr("Progress", 0),0,recipe==0 ? 100 : 99);
        eject=recipe==0 && progress==100 ? CameraMath.clamp(tag.getIntOr("Eject", 0),0,16) : 0;
        ticks=recipe==0 ? 0 : CameraMath.clamp(tag.getIntOr("Interval", 0),0,INTERVAL-1);
    }
    @Override public BlockPos getScreenOpeningData(ServerPlayer player) { return worldPosition; }
    @Override public Component getDisplayName() { return Component.translatable("block.physical_camera.crystal_growth_furnace"); }
    @Override public AbstractContainerMenu createMenu(int id,Inventory bag,Player player) { return new GrowthMenu(id,bag,inventory,meters); }
    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level != null && !level.isClientSide()) dropContents();
        super.preRemoveSideEffects(pos, state);
    }
}
