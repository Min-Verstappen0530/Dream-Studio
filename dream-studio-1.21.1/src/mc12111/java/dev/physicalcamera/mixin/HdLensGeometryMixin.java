package dev.physicalcamera.mixin;

import dev.physicalcamera.HdLensMesh;
import dev.physicalcamera.HdCameraItemModel;
import dev.physicalcamera.HdGlassCoating;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.item.BlockModelWrapper;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ModelRenderProperties;
import net.minecraft.client.resources.model.BlockModelRotation;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Shadow;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.block.model.TextureSlots;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.joml.Vector3f;

@Mixin(BlockModelWrapper.Unbaked.class)
abstract class HdLensGeometryMixin {
    @Shadow public abstract Identifier model();

    @Inject(method = "bake", at = @At("RETURN"), cancellable = true)
    private void physicalCamera$bakeLens(ItemModel.BakingContext context, CallbackInfoReturnable<ItemModel> callback) {
        var baker = context.blockModelBaker();
        var model = baker.getModel(model());
        var slots = model.getTopTextureSlots();
        var sprites = baker.sprites();
        boolean body=physicalCamera$hasTexture(slots, "dream_studio_hd_body");
        boolean lens=physicalCamera$hasTexture(slots, "dream_studio_hd_lens");
        if(!body && !lens) return;
        var base = model.bakeTopGeometry(slots, baker, BlockModelRotation.IDENTITY).getAll();
        var quads = new ArrayList<>(base);
        var glass=new ArrayList<BakedQuad>();
        if(body) {
            var mesh=HdLensMesh.forTexture("item/z8_hd");
            quads.addAll(physicalCamera$faces("body",mesh,sprites.get(slots.getMaterial("dream_studio_hd_body"), model),true,-1,false));
            glass.addAll(physicalCamera$faces("bodyGlass",mesh,sprites.get(slots.getMaterial("dream_studio_hd_body_glass"), model),true,-1,true));
        }
        if(lens) {
            var texture=slots.getMaterial("dream_studio_hd_lens").texture();
            if(!texture.getNamespace().equals("physical_camera")) return;
            var mesh=HdLensMesh.forTexture(texture.getPath());
            if(mesh==null) return;
            boolean mounted=physicalCamera$hasTexture(slots, "dream_studio_hd_mount");
            int part=physicalCamera$hasTexture(slots, "dream_studio_hd_fixed")?0:physicalCamera$hasTexture(slots, "dream_studio_hd_front")?1
                    :physicalCamera$hasTexture(slots, "dream_studio_hd_sleeve")?2:physicalCamera$hasTexture(slots, "dream_studio_hd_tc")?-2:-1;
            String key=texture.getPath()+"/"+mounted+"/"+part;
            quads.addAll(physicalCamera$faces(key,mesh,sprites.get(slots.getMaterial("dream_studio_hd_lens"), model),mounted,part,false));
            if(physicalCamera$hasTexture(slots, "dream_studio_hd_glass"))
                glass.addAll(physicalCamera$faces(key+"/glass",mesh,sprites.get(slots.getMaterial("dream_studio_hd_glass"), model),mounted,part,true));
        }
        var properties = ModelRenderProperties.fromResolvedModel(baker, model, slots);
        ItemModel icon = null;
        if (physicalCamera$hasTexture(slots, "dream_studio_hd_icon")) {
            var iconSprite = sprites.get(slots.getMaterial("dream_studio_hd_icon"), model);
            var face = new ArrayList<BakedQuad>(1);
            physicalCamera$faceBaker(face,iconSprite,false).accept(new Vector3f[] {
                    new Vector3f(0,0,.5f), new Vector3f(1,0,.5f), new Vector3f(1,1,.5f), new Vector3f(0,1,.5f)
            },new float[] {0,1,1,0},new float[] {1,1,0,0},new Vector3f(0,0,1));
            var iconProperties = new ModelRenderProperties(false, iconSprite, ItemTransforms.NO_TRANSFORMS);
            icon = BlockModelWrapperAccess.physicalCamera$model(List.of(), face, iconProperties, stack -> net.minecraft.client.renderer.rendertype.RenderTypes.itemEntityTranslucentCull(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS));
        }
        var shell = BlockModelWrapperAccess.physicalCamera$model(List.of(), quads, properties, stack -> net.minecraft.client.renderer.rendertype.RenderTypes.entityCutout(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS));
        callback.setReturnValue(new HdCameraItemModel(shell, icon, glass, properties));
    }

    @Unique
    private static boolean physicalCamera$hasTexture(TextureSlots slots, String slot) {
        return slots.getMaterial(slot) != null;
    }

    @Unique private static final java.util.Map<String,com.mojang.datafixers.util.Pair<TextureAtlasSprite,List<BakedQuad>>> physicalCamera$meshFaces=new java.util.HashMap<>();
    @Unique private static synchronized List<BakedQuad> physicalCamera$faces(String key,HdLensMesh mesh,TextureAtlasSprite sprite,boolean mounted,int part,boolean glass) {
        var cached=physicalCamera$meshFaces.get(key);
        if(cached!=null && cached.getFirst()==sprite) return cached.getSecond();
        var faces=new ArrayList<BakedQuad>();
        mesh.bake(mounted,part,glass,physicalCamera$faceBaker(faces,sprite,glass));
        physicalCamera$meshFaces.put(key,com.mojang.datafixers.util.Pair.of(sprite,faces));
        return faces;
    }
    @Unique
    private static HdLensMesh.FaceConsumer physicalCamera$faceBaker(List<BakedQuad> quads, TextureAtlasSprite sprite, boolean glass) {
        return (positions,u,v,normal) -> {
            long uv0 = net.minecraft.client.model.geom.builders.UVPair.pack(sprite.getU(u[0]), sprite.getV(v[0]));
            long uv1 = net.minecraft.client.model.geom.builders.UVPair.pack(sprite.getU(u[1]), sprite.getV(v[1]));
            long uv2 = net.minecraft.client.model.geom.builders.UVPair.pack(sprite.getU(u[2]), sprite.getV(v[2]));
            long uv3 = net.minecraft.client.model.geom.builders.UVPair.pack(sprite.getU(u[3]), sprite.getV(v[3]));
            quads.add(new BakedQuad(positions[0], positions[1], positions[2], positions[3], uv0, uv1, uv2, uv3,
                    glass && HdGlassCoating.isOptical(u[0],v[0]) ? 0 : -1,
                    Direction.getApproximateNearest(normal.x,normal.y,normal.z), sprite, true, 0));
        };
    }
}
