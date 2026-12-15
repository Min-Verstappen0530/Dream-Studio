package dev.physicalcamera;

import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;

/** The vanilla item model carries the shell. The renderer submits glass in its own pass. */
public final class HdLensBakedModel extends SimpleBakedModel {
    private static boolean inventoryPortrait;
    private final List<BakedQuad> glass;
    private final BakedModel icon;

    public HdLensBakedModel(BakedModel original, boolean gui3d, List<BakedQuad> solid,
                            Map<Direction,List<BakedQuad>> culled, List<BakedQuad> glass, BakedModel icon) {
        super(solid,culled,original.useAmbientOcclusion(),gui3d,original.usesBlockLight(),
                original.getParticleIcon(),original.getTransforms());
        this.glass = glass;
        this.icon = icon;
    }

    public List<BakedQuad> glass() { return glass; }
    public BakedModel guiModel() { return icon == null ? this : icon; }

    public static boolean inventoryPortrait() { return inventoryPortrait; }

    public static void drawInventoryPortrait(Runnable draw) {
        boolean previous = inventoryPortrait;
        inventoryPortrait = true;
        try {
            draw.run();
        } finally {
            inventoryPortrait = previous;
        }
    }
}
