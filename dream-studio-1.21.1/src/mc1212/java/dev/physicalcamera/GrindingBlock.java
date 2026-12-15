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

public final class GrindingBlock extends MultiBlockWorkstation implements EntityBlock {
    static final String NAME = "lens_grinding_station";
    static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    static final IntegerProperty PART = IntegerProperty.create("part",0,1);
    static final BooleanProperty WORKING = BooleanProperty.create("working");
    static GrindingBlock BLOCK;
    static BlockItem ITEM;
    static MenuType<GrindingMenu> MENU;
    static BlockEntityType<GrindingJob> ENTITY;

    static void register() {
        var id = CameraEquipment.id(NAME);
        var blockKey = ResourceKey.create(Registries.BLOCK,id);
        BLOCK = Registry.register(BuiltInRegistries.BLOCK,blockKey,new GrindingBlock(
                BlockBehaviour.Properties.of().setId(blockKey).strength(3.5f).sound(SoundType.METAL)
                .noOcclusion().pushReaction(PushReaction.BLOCK)));
        var itemKey = ResourceKey.create(Registries.ITEM,id);
        ITEM = Registry.register(BuiltInRegistries.ITEM,itemKey,new BlockItem(BLOCK,new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,id,net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder.create(GrindingJob::new,BLOCK).build());
        MENU = Registry.register(BuiltInRegistries.MENU,id,MenuOpening.position(GrindingMenu::new));
        GrindingMaterials.register();
    }

    private GrindingBlock(Properties p) {
        super(p);
        registerDefaultState(defaultBlockState().setValue(FACING,Direction.NORTH).setValue(PART,0).setValue(WORKING,false));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) { b.add(FACING,PART,WORKING); }
    static BlockPos anchor(BlockPos pos, BlockState state) {
        return pos.below(state.getValue(PART));
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        var state = defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
        var top = ctx.getClickedPos().above();
        var level = ctx.getLevel();
        if (!level.isInWorldBounds(top) || !level.getWorldBorder().isWithinBounds(top)
                || !level.getBlockState(top).canBeReplaced(BlockPlaceContext.at(ctx, top, ctx.getClickedFace()))
                || !level.isUnobstructed(state, top, CollisionContext.empty())) return null;
        return state;
    }
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity owner, ItemStack stack) {
        super.setPlacedBy(level, pos, state, owner, stack);
        level.setBlock(pos.above(), state.setValue(PART,1), UPDATE_ALL);
    }
    @Override public void onRemove(BlockState state,Level level,BlockPos pos,BlockState replacement,boolean moved) {
        if (replacement.is(this)) return;
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof GrindingJob job) job.dropContents();
        super.onRemove(state,level,pos,replacement,moved);
        if(level.isClientSide()) return;
        int partnerPart = 1 - state.getValue(PART);
        var partnerPos = anchor(pos,state).above(partnerPart);
        var partner = level.getBlockState(partnerPos);
        if (partner.is(this) && partner.getValue(PART)==partnerPart && partner.getValue(FACING)==state.getValue(FACING))
            level.removeBlock(partnerPos,false);
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state) {
        return state.getValue(PART)==0 ? new GrindingJob(pos,state) : null;
    }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type) {
        if (level.isClientSide() || type!=ENTITY || state.getValue(PART)!=0) return null;
        return (world,pos,s,entity)->((GrindingJob)entity).advance();
    }
    @Override protected InteractionResult useStation(BlockState state,Level level,BlockPos pos,Player player) {
        if (player instanceof ServerPlayer server && level.getBlockEntity(anchor(pos,state)) instanceof GrindingJob job) server.openMenu(job);
        return InteractionResult.SUCCESS;
    }
}
