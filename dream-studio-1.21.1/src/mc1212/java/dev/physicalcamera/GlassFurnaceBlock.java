package dev.physicalcamera;

import java.util.List;
import java.util.Set;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;

public final class GlassFurnaceBlock extends MultiBlockWorkstation implements EntityBlock {
    static final String NAME = "optical_glass_furnace";
    static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    static final IntegerProperty PART = IntegerProperty.create("part",0,3);
    static final IntegerProperty HEAT=IntegerProperty.create("heat",0,2);
    static GlassFurnaceBlock BLOCK;
    static BlockItem ITEM;
    static MenuType<GlassFurnaceMenu> MENU;
    static BlockEntityType<GlassFurnaceJob> ENTITY;

    static void register() {
        var id = CameraEquipment.id(NAME);
        var blockKey = ResourceKey.create(Registries.BLOCK,id);
        BLOCK = Registry.register(BuiltInRegistries.BLOCK,blockKey,new GlassFurnaceBlock(
                BlockBehaviour.Properties.of().setId(blockKey).strength(3.5f).sound(SoundType.METAL)
                .noOcclusion().lightLevel(state->state.getValue(HEAT)==0 ? 0 : state.getValue(PART)%2==1 ? 10 : 3).pushReaction(PushReaction.BLOCK)));
        var itemKey = ResourceKey.create(Registries.ITEM,id);
        ITEM = Registry.register(BuiltInRegistries.ITEM,itemKey,new BlockItem(BLOCK,new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,id,net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder.create(GlassFurnaceJob::new,BLOCK).build());
        MENU = Registry.register(BuiltInRegistries.MENU,id,MenuOpening.position(GlassFurnaceMenu::new));
        GlassMaterials.register();
        GlassCharge.register();
    }

    private GlassFurnaceBlock(Properties p) {
        super(p);
        registerDefaultState(defaultBlockState().setValue(FACING,Direction.NORTH).setValue(PART,0).setValue(HEAT,0));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) { b.add(FACING,PART,HEAT); }
    static BlockPos at(BlockPos anchor,Direction facing,int part) {
        return anchor.relative(facing.getClockWise(),part%2).above(part/2);
    }
    static BlockPos anchor(BlockPos pos,BlockState state) {
        int part=state.getValue(PART);
        return pos.relative(state.getValue(FACING).getClockWise(),-(part%2)).below(part/2);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        var facing=ctx.getHorizontalDirection().getOpposite();
        var state=defaultBlockState().setValue(FACING,facing);
        var level=ctx.getLevel();
        for (int i=1;i<4;i++) {
            var pos=at(ctx.getClickedPos(),facing,i);
            if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.getBlockState(pos).canBeReplaced(BlockPlaceContext.at(ctx,pos,ctx.getClickedFace()))
                    || !level.isUnobstructed(state,pos,CollisionContext.empty())) return null;
        }
        return state;
    }
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity owner,ItemStack stack) {
        super.setPlacedBy(level,pos,state,owner,stack);
        for (int i=1;i<4;i++) level.setBlock(at(pos,state.getValue(FACING),i),state.setValue(PART,i),UPDATE_ALL);
    }
    @Override public void onRemove(BlockState state,Level level,BlockPos pos,BlockState replacement,boolean moved) {
        if (replacement.is(this)) return;
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof GlassFurnaceJob job) job.dropContents();
        super.onRemove(state,level,pos,replacement,moved);
        if(level.isClientSide()) return;
        var facing=state.getValue(FACING);
        var origin=anchor(pos,state);
        for (int i=0;i<4;i++) {
            var target=at(origin,facing,i);
            var other=level.getBlockState(target);
            if (!pos.equals(target) && other.is(this) && other.getValue(PART)==i && other.getValue(FACING)==facing)
                level.removeBlock(target,false);
        }
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state) {
        return state.getValue(PART)==0 ? new GlassFurnaceJob(pos,state) : null;
    }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type) {
        if (level.isClientSide() || type!=ENTITY || state.getValue(PART)!=0) return null;
        return (world,pos,s,entity)->((GlassFurnaceJob)entity).advance();
    }
    @Override protected InteractionResult useStation(BlockState state,Level level,BlockPos pos,Player player) {
        if (player instanceof ServerPlayer server && level.getBlockEntity(anchor(pos,state)) instanceof GlassFurnaceJob job) server.openMenu(job);
        return InteractionResult.SUCCESS;
    }
}

