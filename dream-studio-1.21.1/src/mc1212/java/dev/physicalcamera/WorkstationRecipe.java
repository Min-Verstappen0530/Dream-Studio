package dev.physicalcamera;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

record WorkstationRecipe(Station station, ItemStack result, List<ItemStack> parts) {
    record Position(int x, int y) {}

    enum Station {
        GROWTH(GrowthBlock.ITEM, "crystal_growth_furnace", 224, 139, at(169,62)),
        METALLURGY(MetallurgyBlock.ITEM, "metallurgy_furnace", 224, 125, at(173,46)),
        GLASS(GlassFurnaceBlock.ITEM, "optical_glass_furnace", 224, 125, at(GlassFurnaceMenu.OUTPUT_X,GlassFurnaceMenu.OUTPUT_Y)),
        GRINDING(GrindingBlock.ITEM, "lens_grinding_station", 192, 92, at(154,51)),
        CASTING(CastingBlock.ITEM, "lens_casting_station", 216, 114, at(171,59)),
        COATING(CoatingBlock.ITEM, "high_temperature_coater", 224, 141, at(165,106)),
        ELECTRONICS(ElectronicsBlock.ITEM, null, 176, 76, at(124,35)),
        CNC(CncBlock.ITEM, null, 304, 134, at(215,59)),
        OPTICAL(OpticalWorkbench.ITEM, null, 304, 134, at(OpticalWorkbenchMenu.OUT_X,OpticalWorkbenchMenu.OUT_Y)),
        CAMERA(BodyAssemblyBlock.ITEM, null, 176, 76, at(124,35)),
        PRINTING(PrinterBlock.ITEM, "photo_printer", 224, 147, at(181,127));

        final Item item;
        final String texture;
        final int width, height;
        final Position output;

        Station(Item item, String texture, int width, int height, Position output) {
            this.item = item;
            this.texture = texture;
            this.width = width;
            this.height = height;
            this.output = output;
        }

        Position input(int index, int size) {
            return switch (this) {
                case GROWTH -> index == size-1 ? at(57,119) : grid(index,36,76,4);
                case METALLURGY -> index == size-1 ? at(50,91) : grid(index,23,34,4);
                case GLASS -> index == size-1 ? at(GlassFurnaceMenu.FUEL_X,GlassFurnaceMenu.FUEL_Y) : grid(index,26,35,4);
                case GRINDING -> index == 0 ? at(88,51) : at(22,51);
                case CASTING -> at(42,27+32*index);
                case COATING -> switch (index) {
                    case 0 -> at(CoatingMenu.RING[0][0],CoatingMenu.RING[0][1]);
                    case 1 -> at(CoatingMenu.OXIDE_X,CoatingMenu.OXIDE_Y);
                    default -> at(CoatingMenu.FUEL_X,CoatingMenu.FUEL_Y);
                };
                case ELECTRONICS, CAMERA -> grid(index,30,17,3);
                case CNC -> index == 0 ? at(139,59) : at(264,61);
                case OPTICAL -> grid(index,OpticalWorkbenchMenu.INPUT_X,OpticalWorkbenchMenu.INPUT_Y,4);
                case PRINTING -> at(25+32*index,127);
            };
        }

        private static Position grid(int index, int x, int y, int columns) {
            return at(x+18*(index%columns),y+18*(index/columns));
        }

        private static Position at(int x,int y) { return new Position(x,y); }
    }

    Position input(int index) { return station.input(index,parts.size()); }
    private static List<WorkstationRecipe> cache;
    static synchronized List<WorkstationRecipe> all() {
        if (cache == null) cache = create();
        return cache;
    }

    private static void add(List<WorkstationRecipe> recipes, Station station, ItemStack result, ItemStack... parts) {
        recipes.add(new WorkstationRecipe(station,result,List.of(parts)));
    }
    private static List<WorkstationRecipe> create() {
        var recipes = new ArrayList<WorkstationRecipe>();
        var lava = new ItemStack(Items.LAVA_BUCKET);
        add(recipes,Station.GROWTH,new ItemStack(GlassMaterials.QUARTZ),
                stack(Items.SAND,GrowthJob.SAND_COST),stack(Items.QUARTZ,GrowthJob.QUARTZ_COST),lava);
        add(recipes,Station.GROWTH,new ItemStack(GrindingMaterials.crystal),stack(Items.GLOWSTONE_DUST,GrowthJob.DUST_COST),lava);
        var acid = CameraItemData.harmingPotion();
        add(recipes,Station.METALLURGY,stack(CoatingMaterials.oxide,MetallurgyCharge.YIELD),
                stack(Items.NETHERITE_SCRAP,5),stack(Items.GOLD_INGOT,2),stack(Items.LAPIS_LAZULI,2),stack(Items.REDSTONE,2),acid,lava);
        for (var recipe : GlassCharge.recipes) {
            var inputs = new ArrayList<ItemStack>();
            inputs.add(stack(GlassMaterials.QUARTZ,GlassCharge.QUARTZ));
            if (recipe.amethyst()>0) inputs.add(stack(Items.AMETHYST_SHARD,recipe.amethyst()));
            if (recipe.gold()>0) inputs.add(stack(Items.GOLD_INGOT,recipe.gold()));
            if (recipe.lapis()>0) inputs.add(stack(Items.LAPIS_LAZULI,recipe.lapis()));
            inputs.add(lava);
            add(recipes,Station.GLASS,new ItemStack(recipe.product()),inputs.toArray(ItemStack[]::new));
        }
        for (var material : List.of(GlassMaterials.OPTICAL,GlassMaterials.ED,GlassMaterials.SUPER_ED,GlassMaterials.SR,GrindingMaterials.crystal)) {
            var input = new ItemStack(material);
            add(recipes,Station.GRINDING,new ItemStack(GrindingMaterials.output(input)),input,new ItemStack(Items.REDSTONE_TORCH));
            var cast = CastingMaterials.output(input);
            if (cast!=null) add(recipes,Station.CASTING,new ItemStack(cast),input,new ItemStack(CastingMaterials.mold),lava);
        }
        for (var bare : CoatingMaterials.uncoatedLenses()) {
            var lens = new ItemStack(bare);
            add(recipes,Station.COATING,new ItemStack(CoatingMaterials.output(lens)),lens,stack(CoatingMaterials.oxide,CoatingJob.OXIDE_COST),lava);
        }
        for (int i=0;i<CncJob.PRODUCT_COUNT;i++)
            add(recipes,Station.CNC,CncJob.result(i),stack(Items.IRON_BLOCK,CncJob.cost(i)),new ItemStack(Items.REDSTONE_BLOCK));
        for (var recipe : OpticalRecipe.all)
            add(recipes,Station.OPTICAL,new ItemStack(recipe.lens()),recipe.materials().stream().map(OpticalRecipe.Material::icon).toArray(ItemStack[]::new));
        for (String id : List.of("electronic_components","full_frame_cmos","medium_format_4433_cmos","nikon_z8","nikon_z8_hd_upgrade","hasselblad_x2d_ii"))
            shaped(recipes,id);
        for (var camera : List.of(CameraEquipment.body,CameraEquipment.bodyHd,CameraEquipment.mediumBody))
            add(recipes,Station.PRINTING,new ItemStack(PrinterBlock.photo),new ItemStack(camera),new ItemStack(PrinterBlock.paper),new ItemStack(PrinterBlock.pigment));
        return List.copyOf(recipes);
    }

    private static ItemStack stack(Item item,int count) { return new ItemStack(item,count); }

    private static void shaped(List<WorkstationRecipe> recipes,String id) {
        String path="/data/physical_camera/recipe/"+id+".json";
        var resource = WorkstationRecipe.class.getResourceAsStream(path);
        if (resource == null) {
            path="/data/physical_camera/recipes/"+id+".json";
            resource = WorkstationRecipe.class.getResourceAsStream(path);
        }
        if (resource == null) throw new IllegalStateException("Missing workstation recipe " + id);
        try (var reader = new InputStreamReader(resource,StandardCharsets.UTF_8)) {
            var data=JsonParser.parseReader(reader).getAsJsonObject();
            var parts=new ArrayList<ItemStack>();
            var counts=data.getAsJsonArray("counts");
            for (var row : data.getAsJsonArray("pattern")) {
                for (char symbol : row.getAsString().toCharArray()) {
                    if (symbol==' ') { parts.add(ItemStack.EMPTY); continue; }
                    var key=data.getAsJsonObject("key").get(String.valueOf(symbol));
                    String item=key.isJsonPrimitive()?key.getAsString():key.getAsJsonObject().get("item").getAsString();
                    parts.add(stack(item(item),counts==null?1:counts.get(parts.size()).getAsInt()));
                }
            }
            var result=data.getAsJsonObject("result");
            var itemId=result.get(result.has("id") ? "id" : "item").getAsString();
            add(recipes,counts==null?Station.ELECTRONICS:Station.CAMERA,
                    stack(item(itemId),result.get("count").getAsInt()),parts.toArray(ItemStack[]::new));
        } catch (java.io.IOException error) { throw new IllegalStateException(path,error); }
    }

    private static Item item(String id) { return BuiltInRegistries.ITEM.getValue(Objects.requireNonNull(ResourceLocation.tryParse(id))); }
}
