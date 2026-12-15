package dev.physicalcamera;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** The placement footprint is solid, but only the machine mesh contributes to its lighting. */
abstract class MultiBlockWorkstation extends WorkstationBlock {
    protected MultiBlockWorkstation(Properties properties) { super(properties); }

    @Override public float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0f;
    }
}
