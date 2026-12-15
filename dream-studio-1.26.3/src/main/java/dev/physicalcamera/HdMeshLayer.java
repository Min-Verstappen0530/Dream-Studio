package dev.physicalcamera;

import java.util.List;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import org.joml.Vector3fc;

public record HdMeshLayer(ItemQuads quads, Vector3fc[] bounds) {
    HdMeshLayer(List<BakedQuad> faces, Vector3fc[] bounds) {
        this(ItemQuads.split(faces),bounds);
    }
}
