package dev.physicalcamera;

import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.gameevent.GameEvent;

final class WallPhotoItem extends Item {
    final PhotoFrames size;
    WallPhotoItem(Properties props,PhotoFrames size) { super(props); this.size=size; }

    @Override public InteractionResult useOn(UseOnContext ctx) {
        var face=ctx.getClickedFace();
        var pos=ctx.getClickedPos().relative(face);
        var player=ctx.getPlayer();
        var stack=ctx.getItemInHand();
        if (face.getAxis()==Direction.Axis.Y || player!=null && !player.mayUseItemAt(pos,face,stack)) return InteractionResult.FAIL;
        var level=ctx.getLevel();
        var photo=new WallPhoto(PhotoFrames.entityType,level);
        if (!photo.mount(pos,face,size,stack) || !photo.survives()) return InteractionResult.FAIL;
        if (!level.isClientSide()) {
            if (!level.addFreshEntity(photo)) return InteractionResult.FAIL;
            photo.playPlacementSound();
            level.gameEvent(player,GameEvent.ENTITY_PLACE,pos);
            if (player==null || !player.getAbilities().instabuild) stack.shrink(1);
        }
        return InteractionResult.SUCCESS;
    }
}
