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

public final class PrinterBlock extends WorkstationBlock implements EntityBlock {
    static final String NAME = "photo_printer";
    static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    static PrinterBlock BLOCK;
    static BlockItem ITEM;
    static MenuType<PrinterMenu> MENU;
    static BlockEntityType<PrinterJob> ENTITY;

    static Item paper, pigment, photo;
    private static Item supply(String name, int max) {
        var key = ResourceKey.create(Registries.ITEM, CameraEquipment.id(name));
        return Registry.register(BuiltInRegistries.ITEM,key,new Item(new Item.Properties().setId(key).stacksTo(max)));
    }
    static void register() {
        paper = supply("photo_paper",64);
        pigment = supply("printer_pigment",64);
        photo = supply("printed_photo",1);
        var id = CameraEquipment.id(NAME);
        var blockKey = ResourceKey.create(Registries.BLOCK,id);
        BLOCK = Registry.register(BuiltInRegistries.BLOCK,blockKey,new PrinterBlock(
                BlockBehaviour.Properties.of().setId(blockKey).strength(3.5f).sound(SoundType.METAL)
                .noOcclusion().pushReaction(PushReaction.BLOCK)));
        var itemKey = ResourceKey.create(Registries.ITEM,id);
        ITEM = Registry.register(BuiltInRegistries.ITEM,itemKey,new BlockItem(BLOCK,new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,id,net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder.create(PrinterJob::new,BLOCK).build());
        MENU = Registry.register(BuiltInRegistries.MENU,id,MenuOpening.position(PrinterMenu::new));
    }

    private PrinterBlock(Properties p) {
        super(p);
        registerDefaultState(defaultBlockState().setValue(FACING,Direction.NORTH));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) { b.add(FACING); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING,ctx.getHorizontalDirection().getOpposite());
    }
    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moved) {
        if (replacement.is(this)) return;
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof PrinterJob job) job.dropContents();
        super.onRemove(state,level,pos,replacement,moved);
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state) {
        return new PrinterJob(pos,state);
    }
    @Override protected InteractionResult useStation(BlockState state,Level level,BlockPos pos,Player player) {
        if (player instanceof ServerPlayer server && level.getBlockEntity(pos) instanceof PrinterJob job) server.openMenu(job);
        return InteractionResult.SUCCESS;
    }
}
