package dev.physicalcamera;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.item.ModelRenderProperties;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

public final class HdCameraItemModel implements ItemModel {
    private final ItemModel shell;
    private final ItemModel icon;
    private final List<BakedQuad> glass;
    private final ModelRenderProperties properties;

    public HdCameraItemModel(ItemModel shell, ItemModel icon, List<BakedQuad> glass, ModelRenderProperties properties) {
        this.shell = shell;
        this.icon = icon;
        this.glass = List.copyOf(glass);
        this.properties = properties;
    }

    @Override
    public void update(ItemStackRenderState state, ItemStack stack, ItemModelResolver resolver,
            ItemDisplayContext display, ClientLevel level, ItemOwner entity, int seed) {
        if (HdLensBakedModel.inventoryPortrait()) return;
        if (display == ItemDisplayContext.GUI && icon != null) {
            icon.update(state, stack, resolver, display, level, entity, seed);
            return;
        }
        shell.update(state, stack, resolver, display, level, entity, seed);
        if (!glass.isEmpty()) {
            var layer = state.newLayer();
            layer.setupSpecialModel(GLASS_RENDERER, glass);
            properties.applyToLayer(layer, display);
        }
    }

    private static final SpecialModelRenderer<List<BakedQuad>> GLASS_RENDERER = new SpecialModelRenderer<>() {
        @Override
        public void submit(List<BakedQuad> faces, ItemDisplayContext display, PoseStack pose, SubmitNodeCollector nodes,
                int light, int overlay, boolean foil, int outline) {
            var material = RenderTypes.itemEntityTranslucentCull(TextureAtlas.LOCATION_BLOCKS);
            nodes.submitCustomGeometry(pose, material, (transform, vertices) -> {
                int tint = HdGlassCoating.tint(transform.pose(), light);
                float red = ((tint >>> 16) & 255) / 255f;
                float green = ((tint >>> 8) & 255) / 255f;
                float blue = (tint & 255) / 255f;
                for (var quad : faces) {
                    if (quad.isTinted()) vertices.putBulkData(transform, quad, red, green, blue, 1, light, overlay);
                    else vertices.putBulkData(transform, quad, 1, 1, 1, 1, light, overlay);
                }
            });
        }

        @Override
        public void getExtents(java.util.function.Consumer<org.joml.Vector3fc> extents) {
            // The opaque shell layer already supplies the dimensions of the assembled item.
        }

        @Override
        public List<BakedQuad> extractArgument(ItemStack stack) {
            return List.of();
        }
    };
}
