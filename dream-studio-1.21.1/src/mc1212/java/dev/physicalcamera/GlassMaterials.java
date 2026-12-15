package dev.physicalcamera;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;

final class GlassMaterials {
    static Item QUARTZ,OPTICAL,ED,SUPER_ED,SR;
    static void register() {
        QUARTZ=material("high_purity_quartz_crystal");
        OPTICAL=material("optical_glass");
        ED=material("ed_glass");
        SUPER_ED=material("super_ed_glass");
        SR=material("sr_glass");
    }

    private static Item material(String path) {
        var id=CameraEquipment.id(path);
        if (BuiltInRegistries.ITEM.containsKey(id)) return BuiltInRegistries.ITEM.getValue(id);
        return Registry.register(BuiltInRegistries.ITEM,id,new Item(new Item.Properties().setId(ResourceKey.create(Registries.ITEM,id))));
    }

    private GlassMaterials() {}
}
