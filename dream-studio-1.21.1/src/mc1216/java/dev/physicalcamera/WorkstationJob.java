package dev.physicalcamera;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

abstract class WorkstationJob extends BlockEntity implements MenuOpening.Position {
    WorkstationJob(BlockEntityType<?> type, BlockPos position, BlockState state) {
        super(type, position, state);
    }

    @Override protected final void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        saveJob(output);
    }

    @Override protected final void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        loadJob(input);
    }

    abstract void saveJob(ValueOutput output);
    abstract void loadJob(ValueInput input);
}
