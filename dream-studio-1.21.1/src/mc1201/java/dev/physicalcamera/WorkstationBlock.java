package dev.physicalcamera;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

abstract class WorkstationBlock extends Block {
    WorkstationBlock(Properties properties) { super(properties); }

    @Override public final InteractionResult use(BlockState state, Level level, BlockPos position, Player player,
                                                 InteractionHand hand, BlockHitResult hit) {
        return useStation(state, level, position, player);
    }

    protected abstract InteractionResult useStation(BlockState state, Level level, BlockPos position, Player player);
}
