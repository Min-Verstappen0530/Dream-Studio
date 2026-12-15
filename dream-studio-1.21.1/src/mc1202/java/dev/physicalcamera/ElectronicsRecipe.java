package dev.physicalcamera;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.datafixers.util.Pair;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.Level;

record ElectronicsRecipe(ShapedRecipe shape, RecipeType<ElectronicsRecipe> station,
                         List<Integer> counts) implements Recipe<CraftingContainer> {
    static final RecipeType<ElectronicsRecipe> TYPE = type("electronics_assembly");
    static final RecipeType<ElectronicsRecipe> BODY_TYPE = type("camera_body_assembly");
    static final RecipeSerializer<ElectronicsRecipe> SERIALIZER = serializer(TYPE);
    static final RecipeSerializer<ElectronicsRecipe> BODY_SERIALIZER = serializer(BODY_TYPE);

    private record Placement(int left, int top, boolean mirrored) {}

    private static RecipeType<ElectronicsRecipe> type(String name) {
        return new RecipeType<>() {
            @Override public String toString() { return "physical_camera:" + name; }
        };
    }

    static void register() {
        register("electronics_assembly", TYPE, SERIALIZER);
        register("camera_body_assembly", BODY_TYPE, BODY_SERIALIZER);
    }

    private static void register(String name, RecipeType<ElectronicsRecipe> type,
                                 RecipeSerializer<ElectronicsRecipe> serializer) {
        var id = CameraEquipment.id(name);
        Registry.register(BuiltInRegistries.RECIPE_TYPE, id, type);
        Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, id, serializer);
    }

    private static RecipeSerializer<ElectronicsRecipe> serializer(RecipeType<ElectronicsRecipe> type) {
        return new RecipeSerializer<>() {
            @Override public Codec<ElectronicsRecipe> codec() {
                Codec<ShapedRecipe> vanilla = RecipeSerializer.SHAPED_RECIPE.codec();
                if (!(vanilla instanceof MapCodec.MapCodecCodec<ShapedRecipe> mapCodec)) {
                    // 1.20.2 reads unwrapped Codecs directly from the recipe JSON object.
                    if (type != BODY_TYPE) {
                        return vanilla.xmap(shape -> new ElectronicsRecipe(shape, type, List.of()), ElectronicsRecipe::shape);
                    }
                    return Codec.pair(vanilla, Codec.intRange(0, 64).listOf().fieldOf("counts").codec()).flatXmap(
                            pair -> validate(new ElectronicsRecipe(pair.getFirst(), type, List.copyOf(pair.getSecond()))),
                            recipe -> DataResult.success(Pair.of(recipe.shape, recipe.counts)));
                }
                var shaped = mapCodec.codec();
                if (type != BODY_TYPE) {
                    return shaped.xmap(shape -> new ElectronicsRecipe(shape, type, List.of()), ElectronicsRecipe::shape).codec();
                }
                MapCodec<ElectronicsRecipe> counted = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        shaped.forGetter(ElectronicsRecipe::shape),
                        Codec.intRange(0, 64).listOf().fieldOf("counts").forGetter(ElectronicsRecipe::counts)
                ).apply(instance, (shape, counts) -> new ElectronicsRecipe(shape, type, List.copyOf(counts))));
                return counted.flatXmap(ElectronicsRecipe::validate, DataResult::success).codec();
            }

            @Override public ElectronicsRecipe fromNetwork(FriendlyByteBuf buffer) {
                var shape = RecipeSerializer.SHAPED_RECIPE.fromNetwork(buffer);
                if (type != BODY_TYPE) return new ElectronicsRecipe(shape, type, List.of());
                List<Integer> counts = new ArrayList<>();
                for (int i = 0; i < shape.getWidth() * shape.getHeight(); i++) counts.add(buffer.readVarInt());
                if (!validCounts(shape, counts)) throw new IllegalArgumentException("Incorrect camera assembly counts");
                return new ElectronicsRecipe(shape, type, List.copyOf(counts));
            }

            @Override public void toNetwork(FriendlyByteBuf buffer, ElectronicsRecipe recipe) {
                RecipeSerializer.SHAPED_RECIPE.toNetwork(buffer, recipe.shape);
                for (int count : recipe.counts) buffer.writeVarInt(count);
            }
        };
    }

    private static DataResult<ElectronicsRecipe> validate(ElectronicsRecipe recipe) {
        return validCounts(recipe.shape, recipe.counts)
                ? DataResult.success(recipe) : DataResult.error(() -> "Incorrect camera assembly counts");
    }

    private static boolean validCounts(ShapedRecipe shape, List<Integer> counts) {
        if (counts.size() != shape.getIngredients().size()) return false;
        for (int i = 0; i < counts.size(); i++) {
            int count = counts.get(i);
            if (count < 0 || count > 64 || shape.getIngredients().get(i).isEmpty() != (count == 0)) return false;
        }
        return true;
    }

    @Override public boolean matches(CraftingContainer grid, Level level) {
        return placement(grid) != null;
    }

    private Placement placement(CraftingContainer grid) {
        int width = shape.getWidth(), height = shape.getHeight();
        for (int top = 0; top <= grid.getHeight() - height; top++) {
            for (int left = 0; left <= grid.getWidth() - width; left++) {
                if (fits(grid, left, top, false)) return new Placement(left, top, false);
                if (fits(grid, left, top, true)) return new Placement(left, top, true);
            }
        }
        return null;
    }

    private boolean fits(CraftingContainer grid, int left, int top, boolean mirrored) {
        for (int y = 0; y < grid.getHeight(); y++) {
            for (int x = 0; x < grid.getWidth(); x++) {
                var stack = grid.getItem(x + y * grid.getWidth());
                int dx = x - left, dy = y - top;
                if (dx < 0 || dx >= shape.getWidth() || dy < 0 || dy >= shape.getHeight()) {
                    if (!stack.isEmpty()) return false;
                } else {
                    int i = sourceIndex(dx, dy, mirrored);
                    if (!shape.getIngredients().get(i).test(stack)) return false;
                    if (!counts.isEmpty() && stack.getCount() < counts.get(i)) return false;
                }
            }
        }
        return true;
    }

    private int sourceIndex(int x, int y, boolean mirrored) {
        return y * shape.getWidth() + (mirrored ? shape.getWidth() - 1 - x : x);
    }

    void writeCosts(CraftingContainer grid, int[] costs) {
        var placement = placement(grid);
        if (placement == null) return;
        for (int dy = 0; dy < shape.getHeight(); dy++) {
            for (int dx = 0; dx < shape.getWidth(); dx++) {
                int slot = (placement.top + dy) * grid.getWidth() + placement.left + dx;
                if (!grid.getItem(slot).isEmpty()) {
                    costs[slot] = counts.isEmpty() ? 1 : counts.get(sourceIndex(dx, dy, placement.mirrored));
                }
            }
        }
    }

    @Override public ItemStack assemble(CraftingContainer grid, RegistryAccess registry) {
        var result = shape.assemble(grid, registry);
        if (station == BODY_TYPE && result.is(CameraEquipment.bodyHd) && grid.getWidth() == 3 && grid.getHeight() == 3) {
            var original = grid.getItem(4);
            if (original.is(CameraEquipment.body)) {
                var upgraded = CameraItemData.copyAs(original, CameraEquipment.bodyHd);
                CameraEquipment.fit(upgraded, CameraEquipment.fittedLens(original));
                return upgraded;
            }
        }
        return result;
    }

    @Override public ItemStack getResultItem(RegistryAccess registry) { return shape.getResultItem(registry); }
    @Override public boolean canCraftInDimensions(int width, int height) { return shape.canCraftInDimensions(width, height); }
    @Override public RecipeType<ElectronicsRecipe> getType() { return station; }
    @Override public RecipeSerializer<ElectronicsRecipe> getSerializer() {
        return station == BODY_TYPE ? BODY_SERIALIZER : SERIALIZER;
    }
}
