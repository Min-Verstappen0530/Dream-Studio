package dev.physicalcamera;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

abstract class WorkstationJob extends BlockEntity implements MenuOpening.Position {
    WorkstationJob(BlockEntityType<?> type, BlockPos position, BlockState state) {
        super(type, position, state);
    }

    @Override protected final void saveAdditional(CompoundTag tag, HolderLookup.Provider registry) {
        super.saveAdditional(tag, registry);
        saveJob(tag, new ItemStorage(registry));
    }

    @Override protected final void loadAdditional(CompoundTag tag, HolderLookup.Provider registry) {
        super.loadAdditional(tag, registry);
        loadJob(tag, new ItemStorage(registry));
    }

    abstract void saveJob(CompoundTag tag, ItemStorage storage);
    abstract void loadJob(CompoundTag tag, ItemStorage storage);

    record ItemStorage(HolderLookup.Provider registry) {
        CompoundTag save(CompoundTag tag, SimpleContainer inventory) {
            return ContainerHelper.saveAllItems(tag, inventory.getItems(), registry);
        }

        void load(CompoundTag tag, SimpleContainer inventory) {
            ContainerHelper.loadAllItems(tag, inventory.getItems(), registry);
        }

        Tag save(ItemStack stack) { return stack.save(registry); }
        ItemStack load(CompoundTag tag) { return ItemStack.parse(registry, tag).orElse(ItemStack.EMPTY); }
    }
}
