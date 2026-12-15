package dev.physicalcamera;

import java.util.List;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import org.joml.Vector3fc;

public record HdMeshLayer(List<BakedQuad> quads, Vector3fc[] bounds) {
    public HdMeshLayer {
        quads = List.copyOf(quads);
    }
}
