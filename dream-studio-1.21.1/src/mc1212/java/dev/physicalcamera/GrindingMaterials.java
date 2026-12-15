package dev.physicalcamera;

import java.util.*;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.Container;
import net.minecraft.world.item.*;

final class GrindingMaterials {
    private static final Map<Item, Item> PAIRS = new HashMap<>();
    static Item crystal;
    static void register() {
        String crystalId = "calcium_fluoride_crystal";
        crystal = material(crystalId);
        PAIRS.put(GlassMaterials.OPTICAL, OpticalMaterials.REGULAR);
        PAIRS.put(GlassMaterials.ED, OpticalMaterials.ED);
        PAIRS.put(GlassMaterials.SUPER_ED, BuiltInRegistries.ITEM.getValue(CameraEquipment.id("super_ed_lens")));
        PAIRS.put(GlassMaterials.SR, OpticalMaterials.SR);
        PAIRS.put(crystal, BuiltInRegistries.ITEM.getValue(CameraEquipment.id("fluorite_lens")));
    }
    private static Item material(String name) {
        var id = CameraEquipment.id(name);
        if (BuiltInRegistries.ITEM.containsKey(id)) return BuiltInRegistries.ITEM.getValue(id);
        var key = ResourceKey.create(Registries.ITEM, id);
        var item = Registry.register(BuiltInRegistries.ITEM, key, new Item(new Item.Properties().setId(key)));
        return item;
    }
    static Item output(ItemStack stack) { return stack.isEmpty() ? null : PAIRS.get(stack.getItem()); }
}
