package dev.physicalcamera;

import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.painting.Painting;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.*;

final class WallPhoto extends Painting {
    private static final EntityDataAccessor<ItemStack> PRINT=SynchedEntityData.defineId(WallPhoto.class,EntityDataSerializers.ITEM_STACK);

    WallPhoto(EntityType<? extends WallPhoto> type,Level level) { super(type,level); }
    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data); data.define(PRINT,ItemStack.EMPTY);
    }
    boolean mount(BlockPos anchor,Direction face,PhotoFrames size,ItemStack stack) {
        var key=ResourceKey.create(Registries.PAINTING_VARIANT,CameraEquipment.id("photo_frame_"+size.name));
        var variant=registryAccess().lookupOrThrow(Registries.PAINTING_VARIANT).get(key);
        int length=PrinterPhoto.pixels(stack).length;
        if (variant.isEmpty() || length==0 || length>PrinterPhoto.LIMIT) return false;
        pos=anchor.immutable();
        applyImplicitComponent(net.minecraft.core.component.DataComponents.PAINTING_VARIANT,variant.get());
        setDirection(face);
        entityData.set(PRINT,stack.copyWithCount(1));
        return true;
    }
    ItemStack contents() { return entityData.get(PRINT); }
    @Override public ItemStack getPickResult() { return contents().copy(); }
    @Override protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        if (!contents().isEmpty()) out.store("MountedPhoto",ItemStack.CODEC,contents());
    }
    @Override protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        entityData.set(PRINT,in.read("MountedPhoto",ItemStack.CODEC).orElse(ItemStack.EMPTY));
    }
    @Override public void dropItem(ServerLevel server,Entity breaker) {
        if (!server.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.ENTITY_DROPS)) return;
        playSound(SoundEvents.PAINTING_BREAK,1,1);
        if (!(breaker instanceof Player player && player.hasInfiniteMaterials()) && !contents().isEmpty())
            spawnAtLocation(server,contents().copy(),0);
    }
}
