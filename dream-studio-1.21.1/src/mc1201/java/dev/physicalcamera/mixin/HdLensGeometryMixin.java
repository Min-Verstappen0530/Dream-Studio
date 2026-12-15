package dev.physicalcamera.mixin;

import dev.physicalcamera.HdLensMesh;
import dev.physicalcamera.HdLensBakedModel;
import dev.physicalcamera.HdGlassCoating;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.joml.Vector3f;

@Mixin(BlockModel.class)
abstract class HdLensGeometryMixin {
    @Shadow public abstract boolean hasTexture(String slot);
    @Shadow public abstract Material getMaterial(String slot);

    @Inject(method = "bake(Lnet/minecraft/client/resources/model/ModelBaker;Lnet/minecraft/client/renderer/block/model/BlockModel;Ljava/util/function/Function;Lnet/minecraft/client/resources/model/ModelState;Lnet/minecraft/resources/ResourceLocation;Z)Lnet/minecraft/client/resources/model/BakedModel;",
            at = @At("RETURN"), cancellable = true)
    private void physicalCamera$bakeLens(ModelBaker baker, BlockModel model, Function<Material,TextureAtlasSprite> textures,
                                         ModelState state, net.minecraft.resources.ResourceLocation modelId, boolean gui3d, CallbackInfoReturnable<BakedModel> callback) {
        boolean body=hasTexture("dream_studio_hd_body");
        boolean lens=hasTexture("dream_studio_hd_lens");
        if (!body && !lens && !hasTexture("dream_studio_hd_icon")) return;
        var original=callback.getReturnValue();
        var random=RandomSource.create(0);
        var quads=new ArrayList<>(original.getQuads(null,null,random));
        var parts=new ArrayList<HdLensBakedModel.Component>(2);
        if(body) {
            var mesh=HdLensMesh.forTexture("item/z8_hd");
            parts.add(new HdLensBakedModel.Component(mesh,true,-1,
                    textures.apply(getMaterial("dream_studio_hd_body")),
                    textures.apply(getMaterial("dream_studio_hd_body_glass"))));
        }
        if(lens) {
            var texture=getMaterial("dream_studio_hd_lens").texture();
            if(!texture.getNamespace().equals("physical_camera")) return;
            var mesh=HdLensMesh.forTexture(texture.getPath());
            if(mesh==null) return;
            boolean mounted=hasTexture("dream_studio_hd_mount");
            int part=hasTexture("dream_studio_hd_fixed")?0:hasTexture("dream_studio_hd_front")?1
                    :hasTexture("dream_studio_hd_sleeve")?2:hasTexture("dream_studio_hd_tc")?-2:-1;
            parts.add(new HdLensBakedModel.Component(mesh,mounted,part,
                    textures.apply(getMaterial("dream_studio_hd_lens")),hasTexture("dream_studio_hd_glass")
                    ? textures.apply(getMaterial("dream_studio_hd_glass")):null));
        }
        var culled = new EnumMap<Direction,List<BakedQuad>>(Direction.class);
        for (var dir : Direction.values()) culled.put(dir,original.getQuads(null,dir,random));
        BakedModel icon = null;
        if (hasTexture("dream_studio_hd_icon")) {
            var iconSprite = textures.apply(getMaterial("dream_studio_hd_icon"));
            var face = new ArrayList<BakedQuad>(1);
            physicalCamera$faceBaker(face,iconSprite,false).accept(new Vector3f[] {
                    new Vector3f(0,0,.5f), new Vector3f(1,0,.5f), new Vector3f(1,1,.5f), new Vector3f(0,1,.5f)
            },new float[] {0,1,1,0},new float[] {1,1,0,0},new Vector3f(0,0,1));
            var iconCull = new EnumMap<Direction,List<BakedQuad>>(Direction.class);
            for (var dir : Direction.values()) iconCull.put(dir,List.of());
            icon = new SimpleBakedModel(face,iconCull,false,false,false,iconSprite,ItemTransforms.NO_TRANSFORMS,ItemOverrides.EMPTY);
        }
        if (parts.isEmpty()) {
            callback.setReturnValue(new HdLensBakedModel(original,gui3d,quads,culled,List.of(),icon));
        } else {
            callback.setReturnValue(new HdLensBakedModel(original,gui3d,quads,culled,parts,icon,HdLensGeometryMixin::physicalCamera$faceBaker));
        }
    }

    @Unique
    private static HdLensMesh.FaceConsumer physicalCamera$faceBaker(List<BakedQuad> quads, TextureAtlasSprite sprite, boolean glass) {
        return (positions,u,v,normal) -> {
            int[] data = new int[32];
            for (int i = 0; i < 4; i++) {
                int index = i*8;
                var position = positions[i];
                data[index] = Float.floatToRawIntBits(position.x);
                data[index+1] = Float.floatToRawIntBits(position.y);
                data[index+2] = Float.floatToRawIntBits(position.z);
                data[index+3] = -1;
                data[index+4] = Float.floatToRawIntBits(sprite.getU(u[i]*16));
                data[index+5] = Float.floatToRawIntBits(sprite.getV(v[i]*16));
            }
            quads.add(new BakedQuad(data,glass && HdGlassCoating.isOptical(u[0],v[0]) ? 0 : -1,
                    Direction.getNearest(normal.x,normal.y,normal.z),sprite,true));
        };
    }
}
