package dev.physicalcamera;

import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.menu.v1.ExtendedMenuType;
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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;

public final class ElectronicsBlock extends Block {
    static final String NAME = "electronics_assembly_station";
    static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    static ElectronicsBlock BLOCK;
    static BlockItem ITEM;
    static net.minecraft.world.inventory.MenuType<ElectronicsMenu> MENU;
    static Item fullFrame,mediumFormat;

    static void register() {
        fullFrame=material("full_frame_cmos");
        mediumFormat=material("medium_format_4433_cmos");
        ElectronicsRecipe.register();
        var id = CameraEquipment.id(NAME);
        var blockKey = ResourceKey.create(Registries.BLOCK,id);
        BLOCK = Registry.register(BuiltInRegistries.BLOCK,blockKey,new ElectronicsBlock(
                BlockBehaviour.Properties.of().setId(blockKey).strength(3.5f).sound(SoundType.METAL)
                .noOcclusion().pushReaction(PushReaction.IMMOVEABLE)));
        var itemKey = ResourceKey.create(Registries.ITEM,id);
        ITEM = Registry.register(BuiltInRegistries.ITEM,itemKey,new BlockItem(BLOCK,new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        MENU = Registry.register(BuiltInRegistries.MENU,id,new ExtendedMenuType<>((menuId,bag,pos)->new ElectronicsMenu(menuId,bag),BlockPos.STREAM_CODEC));
    }

    private static Item material(String path) {
        var id=CameraEquipment.id(path);
        if (BuiltInRegistries.ITEM.containsKey(id)) return BuiltInRegistries.ITEM.getValue(id);
        var key=net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.ITEM,id);
        return Registry.register(BuiltInRegistries.ITEM,key,new Item(new Item.Properties().setId(key)));
    }

    private ElectronicsBlock(Properties p) {
        super(p);
        registerDefaultState(defaultBlockState().setValue(FACING,Direction.NORTH));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) { b.add(FACING); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING,ctx.getHorizontalDirection().getOpposite());
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit) {
        if (player instanceof ServerPlayer server) {
            var access=net.minecraft.world.inventory.ContainerLevelAccess.create(level,pos);
            server.openMenu(new net.fabricmc.fabric.api.menu.v1.ExtendedMenuProvider<BlockPos>() {
                public BlockPos getScreenOpeningData(ServerPlayer p) { return pos; }
                public net.minecraft.network.chat.Component getDisplayName() { return getName(); }
                public net.minecraft.world.inventory.AbstractContainerMenu createMenu(int id,net.minecraft.world.entity.player.Inventory bag,Player p) {
                    return new ElectronicsMenu(id,bag,access);
                }
            });
        }
        return InteractionResult.SUCCESS;
    }
}
