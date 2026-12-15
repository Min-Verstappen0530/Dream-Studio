package dev.physicalcamera.mixin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.shaderpack.IdMap", remap = false)
abstract class IrisRayWorkstationLightingMixin {
    // In Ray, 400 is beyond the partial-shape range and below the light and solid ranges.
    @Unique private static final String physicalCamera$terrainId = "block.400";
    @Unique private static final List<String> physicalCamera$workstations = List.of(
            "camera_assembly_workbench", "crystal_growth_furnace", "five_axis_cnc",
            "high_temperature_coater", "lens_casting_station", "lens_grinding_station",
            "optical_glass_furnace", "optical_workbench");

    @Inject(method = "readProperties", at = @At("RETURN"), cancellable = true, require = 0)
    private static void physicalCamera$mapWorkstationVoxels(Path shaders, String filename,
                                                            CallbackInfoReturnable<String> callback) {
        String source = callback.getReturnValue();
        if (!filename.equals("block.properties") || source == null || !source.contains("# Ray block.properties")
                || Pattern.compile("(?m)^\\s*block\\.400\\b").matcher(source).find()
                || !physicalCamera$usesRayVoxelLayout(shaders)) {
            return;
        }

        List<String> unmapped = new ArrayList<>();
        for (String workstation : physicalCamera$workstations) {
            String id = "physical_camera:" + workstation;
            if (!Pattern.compile("(?:^|[\\s=])" + id + "(?=$|[\\s:\\\\])").matcher(source).find()) {
                unmapped.add(id);
            }
        }
        if (!unmapped.isEmpty()) {
            // Keep the terrain material and shadow mesh. Only remove the full-cell voxel occluder.
            callback.setReturnValue(source + "\n" + physicalCamera$terrainId + " = "
                    + String.join(" ", unmapped) + "\n");
        }
    }

    @Unique
    private static boolean physicalCamera$usesRayVoxelLayout(Path shaders) {
        try {
            String ids = Files.readString(shaders.resolve("lib/ids/block_ids.glsl"));
            return ids.contains("const int BLOCK_LIGHT_BASE = 1000;")
                    && ids.contains("const int BLOCK_COLOR_FIRST = 2000;")
                    && Files.readString(shaders.resolve("lib/light/trace.glsl")).contains("if (id < 400)")
                    && Files.readString(shaders.resolve("program/light/shadow_terrain.vsh"))
                            .contains("voxelizeTerrainVertex(playerPos, at_midBlock.xyz / 64.0, blockId, emission)");
        } catch (IOException unavailable) {
            return false;
        }
    }
}
