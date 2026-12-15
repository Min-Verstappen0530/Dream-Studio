package dev.physicalcamera;

import java.util.List;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;

record ElectronicsRecipe(ShapedRecipe shape,RecipeType<ElectronicsRecipe> station,List<Integer> counts) implements Recipe<CraftingInput> {
    static final RecipeType<ElectronicsRecipe> TYPE=type("electronics_assembly");
    static final RecipeType<ElectronicsRecipe> BODY_TYPE=type("camera_body_assembly");
    private static RecipeType<ElectronicsRecipe> type(String name) {
        return new RecipeType<>() {
            @Override public String toString() { return "physical_camera:"+name; }
        };
    }
    static final RecipeSerializer<ElectronicsRecipe> SERIALIZER=serializer(TYPE);
    static final RecipeSerializer<ElectronicsRecipe> BODY_SERIALIZER=serializer(BODY_TYPE);
    private static RecipeSerializer<ElectronicsRecipe> serializer(RecipeType<ElectronicsRecipe> type) {
        MapCodec<ShapedRecipe> vanilla=RecipeSerializer.SHAPED_RECIPE.codec();
        StreamCodec<RegistryFriendlyByteBuf,ShapedRecipe> vanillaStream=RecipeSerializer.SHAPED_RECIPE.streamCodec();
        MapCodec<ElectronicsRecipe> map;
        StreamCodec<RegistryFriendlyByteBuf,ElectronicsRecipe> stream;
        if(type==BODY_TYPE) {
            map=RecordCodecBuilder.mapCodec(i->i.group(
                    vanilla.forGetter(ElectronicsRecipe::shape),
                    Codec.intRange(0,64).listOf(1,9).fieldOf("counts").forGetter(ElectronicsRecipe::counts)
            ).apply(i,(shape,counts)->new ElectronicsRecipe(shape,type,counts)));
            stream=StreamCodec.composite(vanillaStream,ElectronicsRecipe::shape,
                    ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(9)),ElectronicsRecipe::counts,
                    (shape,counts)->new ElectronicsRecipe(shape,type,counts));
        } else {
            map=vanilla.xmap(shape->new ElectronicsRecipe(shape,type,List.of()),ElectronicsRecipe::shape);
            stream=vanillaStream.map(shape->new ElectronicsRecipe(shape,type,List.of()),ElectronicsRecipe::shape);
        }
        return new RecipeSerializer<>() {
            public MapCodec<ElectronicsRecipe> codec() { return map; }
            public StreamCodec<RegistryFriendlyByteBuf,ElectronicsRecipe> streamCodec() { return stream; }
        };
    }
    static void register() {
        register("electronics_assembly",TYPE,SERIALIZER);
        register("camera_body_assembly",BODY_TYPE,BODY_SERIALIZER);
    }
    private static void register(String name,RecipeType<ElectronicsRecipe> type,RecipeSerializer<ElectronicsRecipe> serializer) {
        var id=CameraEquipment.id(name);
        Registry.register(BuiltInRegistries.RECIPE_TYPE,id,type);
        Registry.register(BuiltInRegistries.RECIPE_SERIALIZER,id,serializer);
    }
    @Override public boolean matches(CraftingInput input,Level level) { return shape.matches(input,level) && (counts.isEmpty() || fits(input,false) || fits(input,true)); }
    private int sourceIndex(int x,int y,boolean mirrored) {
        int width=shape.getWidth();
        return y*width+(mirrored ? width-1-x : x);
    }
    private boolean fits(CraftingInput input,boolean mirrored) {
        if(counts.size()!=input.size()) return false;
        for(int y=0;y<input.height();y++) for(int x=0;x<input.width();x++) {
            int i=sourceIndex(x,y,mirrored);
            var stack=input.getItem(x,y);
            var ingredient=shape.getIngredients().get(i);
            if(stack.isEmpty()) {
                if(!ingredient.isEmpty() || counts.get(i)!=0) return false;
            } else if(!ingredient.test(stack) || counts.get(i)<1 || stack.getCount()<counts.get(i)) return false;
        }
        return true;
    }
    void writeCosts(CraftingInput.Positioned positioned,int[] costs) {
        var input=positioned.input();
        boolean mirror=!counts.isEmpty() && !fits(input,false);
        for(int y=0;y<input.height();y++) for(int x=0;x<input.width();x++) {
            if(!input.getItem(x,y).isEmpty())
                costs[(positioned.top()+y)*3+positioned.left()+x]=counts.isEmpty() ? 1 : counts.get(sourceIndex(x,y,mirror));
        }
    }
    @Override public RecipeType<ElectronicsRecipe> getType() { return station; }
    @Override public RecipeSerializer<ElectronicsRecipe> getSerializer() { return station==BODY_TYPE ? BODY_SERIALIZER : SERIALIZER; }
    @Override public ItemStack assemble(CraftingInput input,net.minecraft.core.HolderLookup.Provider lookup) {
        var result=shape.assemble(input,lookup);
        if(station==BODY_TYPE && result.is(CameraEquipment.bodyHd) && input.width()==3 && input.height()==3) {
            var original=input.getItem(1,1);
            if(original.is(CameraEquipment.body)) {
                var upgraded=CameraItemData.copyAs(original,CameraEquipment.bodyHd);
                CameraEquipment.fit(upgraded,CameraEquipment.fittedLens(original));
                return upgraded;
            }
        }
        return result;
    }
    @Override public ItemStack getResultItem(net.minecraft.core.HolderLookup.Provider lookup) { return shape.getResultItem(lookup); }
    @Override public boolean canCraftInDimensions(int width,int height) { return shape.canCraftInDimensions(width,height); }
}
