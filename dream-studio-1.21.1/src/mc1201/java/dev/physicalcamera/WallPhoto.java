package dev.physicalcamera;

import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.Painting;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.*;

final class WallPhoto extends Painting {
    private static final EntityDataAccessor<ItemStack> PRINT=SynchedEntityData.defineId(WallPhoto.class,EntityDataSerializers.ITEM_STACK);

    WallPhoto(EntityType<? extends WallPhoto> type,Level level) { super(type,level); }
    @Override protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(PRINT,ItemStack.EMPTY);
    }
    boolean mount(BlockPos anchor,Direction face,PhotoFrames size,ItemStack stack) {
        int length=PrinterPhoto.pixels(stack).length;
        if (length==0 || length>PrinterPhoto.LIMIT) return false;
        pos=anchor.immutable();
        setVariant(size.variant);
        setDirection(face);
        entityData.set(PRINT,stack.copyWithCount(1));
        return true;
    }
    ItemStack contents() { return entityData.get(PRINT); }
    @Override public ItemStack getPickResult() { return contents().copy(); }
    @Override public void addAdditionalSaveData(net.minecraft.nbt.CompoundTag out) {
        super.addAdditionalSaveData(out);
        if (!contents().isEmpty()) out.put("MountedPhoto",contents().save(new net.minecraft.nbt.CompoundTag()));
    }
    @Override public void readAdditionalSaveData(net.minecraft.nbt.CompoundTag in) {
        super.readAdditionalSaveData(in);
        entityData.set(PRINT,in.contains("MountedPhoto") ? ItemStack.of(in.getCompound("MountedPhoto")) : ItemStack.EMPTY);
    }
    @Override public void dropItem( Entity breaker) {
        if (!level().getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOENTITYDROPS)) return;
        playSound(SoundEvents.PAINTING_BREAK,1,1);
        if (!(breaker instanceof Player player && player.getAbilities().instabuild) && !contents().isEmpty())
            spawnAtLocation( contents().copy(),0);
    }
}
