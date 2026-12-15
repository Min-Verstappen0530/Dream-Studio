package dev.physicalcamera;

import java.util.*;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.Container;
import net.minecraft.world.item.*;

final class CoatingMaterials {
    private static final Map<Item, Item> PAIRS = new LinkedHashMap<>();
    static Collection<Item> uncoatedLenses() { return Collections.unmodifiableSet(PAIRS.keySet()); }
    static Item oxide;

    static void register() {
        oxide = material("rare_metal_oxide");
        for (String id : List.of("optical_lens", "ed_lens", "super_ed_lens", "aspheric_lens",
                "aspheric_ed_lens", "aspheric_super_ed_lens", "fluorite_lens", "sr_lens", "aspheric_sr_lens")) {
            Item input = material(id);
            var product = CameraEquipment.id("coated_" + id);
            if (!BuiltInRegistries.ITEM.containsKey(product)) throw new IllegalStateException("Missing coated lens " + product);
            PAIRS.put(input, BuiltInRegistries.ITEM.getValue(product));
        }
    }
    private static Item material(String name) {
        var id = CameraEquipment.id(name);
        if (BuiltInRegistries.ITEM.containsKey(id)) return BuiltInRegistries.ITEM.getValue(id);
        var key = ResourceKey.create(Registries.ITEM, id);
        return Registry.register(BuiltInRegistries.ITEM, key, new Item(new Item.Properties().setId(key)));
    }
    static Item output(ItemStack stack) { return stack.isEmpty() ? null : PAIRS.get(stack.getItem()); }
    static boolean ready(Container inventory) {
        ItemStack stock = inventory.getItem(CoatingMenu.OXIDE);
        if (!stock.is(oxide) || stock.getCount() < CoatingJob.OXIDE_COST
                || !inventory.getItem(CoatingMenu.FUEL).is(Items.LAVA_BUCKET)) return false;
        for (int i = 0; i < CoatingMenu.LENSES; i++) {
            ItemStack lens = inventory.getItem(i);
            if (!lens.isEmpty() && (lens.getCount() != 1 || output(lens) == null)) return false;
        }
        return true;
    }
}
