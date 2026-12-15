package dev.physicalcamera;

import net.minecraft.core.BlockPos;
import dev.physicalcamera.mixin.SimpleContainerAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

abstract class WorkstationJob extends BlockEntity implements MenuOpening.Position {
    private static final ItemStorage ITEM_STORAGE = new ItemStorage();

    WorkstationJob(BlockEntityType<?> type, BlockPos position, BlockState state) {
        super(type, position, state);
    }

    @Override protected final void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        saveJob(tag, ITEM_STORAGE);
    }

    @Override public final void load(CompoundTag tag) {
        super.load(tag);
        loadJob(tag, ITEM_STORAGE);
    }

    abstract void saveJob(CompoundTag tag, ItemStorage storage);
    abstract void loadJob(CompoundTag tag, ItemStorage storage);

    static final class ItemStorage {
        CompoundTag save(CompoundTag tag, SimpleContainer inventory) {
            return ContainerHelper.saveAllItems(tag, ((SimpleContainerAccess) inventory).physicalCamera$items());
        }

        void load(CompoundTag tag, SimpleContainer inventory) {
            ContainerHelper.loadAllItems(tag, ((SimpleContainerAccess) inventory).physicalCamera$items());
        }

        Tag save(ItemStack stack) { return stack.save(new CompoundTag()); }
        ItemStack load(CompoundTag tag) { return tag.isEmpty() ? ItemStack.EMPTY : ItemStack.of(tag); }
    }
}
