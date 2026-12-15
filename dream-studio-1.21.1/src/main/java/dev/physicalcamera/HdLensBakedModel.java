package dev.physicalcamera;

import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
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
                original.getParticleIcon(),original.getTransforms(),original.getOverrides());
        this.glass = glass;
        this.icon = icon;
    }

    @FunctionalInterface
    public interface Baker {
        HdLensMesh.FaceConsumer forLayer(List<BakedQuad> output,TextureAtlasSprite sprite,boolean glass);
    }
    public record Component(HdLensMesh mesh,boolean mounted,int part,TextureAtlasSprite shell,TextureAtlasSprite glass) {}
    private record Mount(HdLensMesh mesh,boolean mounted,TextureAtlasSprite shell,TextureAtlasSprite glass) {}
    private static final Map<Mount,Sections> PARTS=new HashMap<>();
    private static final Map<HdLensBakedModel,Geometry> GEOMETRY=new IdentityHashMap<>();
    private static final class Sections {
        final List<List<BakedQuad>> lists=new ArrayList<>(6);
        long used;
        Sections(Mount mount,Baker baker) {
            var consumers=new HdLensMesh.FaceConsumer[6];
            for(int i=0;i<6;i++) {
                var list=new ArrayList<BakedQuad>();
                lists.add(list);
                var sprite=i<3?mount.shell:mount.glass;
                if(sprite!=null) consumers[i]=baker.forLayer(list,sprite,i>=3);
            }
            if(!mount.mesh.decode(mount.mounted,consumers,true)) lists.forEach(List::clear);
        }
        void append(List<BakedQuad> into,int part,int base) {
            if(part>=0) into.addAll(lists.get(base+part));
            else {
                into.addAll(lists.get(base));
                into.addAll(lists.get(base+(part==-2?2:1)));
            }
        }
    }
    private static final class Geometry {
        final List<BakedQuad> shell,glass=new ArrayList<>();
        final List<Sections> sources=new ArrayList<>(2);
        long used;
        Geometry(HdLensBakedModel model) {
            shell=new ArrayList<>(model.base);
            for(var c:model.components) {
                var key=new Mount(c.mesh,c.mounted,c.shell,c.glass);
                var sections=PARTS.computeIfAbsent(key,k->new Sections(k,model.baker));
                sources.add(sections);
                sections.append(shell,c.part,0);
                sections.append(glass,c.part,3);
            }
        }
    }
    private List<Component> components;
    private List<BakedQuad> base;
    private Baker baker;
    public HdLensBakedModel(BakedModel original,boolean gui3d,List<BakedQuad> base,
                            Map<Direction,List<BakedQuad>> culled,List<Component> components,BakedModel icon,Baker baker) {
        this(original,gui3d,base,culled,List.of(),icon);
        this.base=base;
        this.components=List.copyOf(components);
        this.baker=baker;
    }

    private Geometry geometry() {
        synchronized(HdLensBakedModel.class) {
            var data=GEOMETRY.computeIfAbsent(this,Geometry::new);
            data.used=System.nanoTime();
            for(int i=0;i<data.sources.size();i++) data.sources.get(i).used=data.used;
            return data;
        }
    }
    static synchronized void trim(long cutoff) {
        if(GEOMETRY.isEmpty())return;
        GEOMETRY.values().removeIf(data->data.used<cutoff);
        PARTS.values().removeIf(data->data.used<cutoff);
    }
    @Override public List<BakedQuad> getQuads(BlockState state,Direction side,RandomSource random) {
        return components==null || side!=null ? super.getQuads(state,side,random) : geometry().shell;
    }
    public List<BakedQuad> glass() { return components==null ? glass : geometry().glass; }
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
