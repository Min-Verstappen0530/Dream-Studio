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

public final class MetallurgyBlock extends WorkstationBlock implements EntityBlock {
    static final String NAME = "metallurgy_furnace";
    static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    static final IntegerProperty LID = IntegerProperty.create("lid",0,2);
    static MetallurgyBlock BLOCK;
    static BlockItem ITEM;
    static MenuType<MetallurgyMenu> MENU;
    static BlockEntityType<MetallurgyJob> ENTITY;

    static void register() {
        var id = CameraEquipment.id(NAME);
        var blockKey = ResourceKey.create(Registries.BLOCK,id);
        BLOCK = Registry.register(BuiltInRegistries.BLOCK,blockKey,new MetallurgyBlock(
                BlockBehaviour.Properties.of().setId(blockKey).strength(3.5f).sound(SoundType.METAL)
                .noOcclusion().lightLevel(state -> switch (state.getValue(LID)) { case 2 -> 13; case 1 -> 5; default -> 0; }).pushReaction(PushReaction.BLOCK)));
        var itemKey = ResourceKey.create(Registries.ITEM,id);
        ITEM = Registry.register(BuiltInRegistries.ITEM,itemKey,new BlockItem(BLOCK,new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,id,net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder.create(MetallurgyJob::new,BLOCK).build());
        MENU = Registry.register(BuiltInRegistries.MENU,id,MenuOpening.position(MetallurgyMenu::new));
    }

    private MetallurgyBlock(Properties p) {
        super(p);
        registerDefaultState(defaultBlockState().setValue(FACING,Direction.NORTH).setValue(LID,0));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) { b.add(FACING,LID); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING,ctx.getHorizontalDirection().getOpposite());
    }
    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moved) {
        if (replacement.is(this)) return;
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof MetallurgyJob job) job.dropContents();
        super.onRemove(state,level,pos,replacement,moved);
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state) {
        return new MetallurgyJob(pos,state);
    }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type) {
        if (level.isClientSide() || type!=ENTITY) return null;
        return (world,pos,s,entity)->((MetallurgyJob)entity).advance();
    }
    @Override protected InteractionResult useStation(BlockState state,Level level,BlockPos pos,Player player) {
        if (player instanceof ServerPlayer server && level.getBlockEntity(pos) instanceof MetallurgyJob job) server.openMenu(job);
        return InteractionResult.SUCCESS;
    }
}
