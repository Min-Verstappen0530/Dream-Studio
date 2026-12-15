package dev.physicalcamera;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;

final class OpticalMaterials {
    static Item ELECTRONIC,STRUCTURAL,SR,ASPHERICAL_SR,REGULAR,ED,ASPHERICAL;

    static void register() {
        ELECTRONIC=material("electronic_components");
        STRUCTURAL=material("structural_components");
        SR=material("sr_lens");
        ASPHERICAL_SR=material("aspheric_sr_lens");
        REGULAR=material("optical_lens");
        ED=material("ed_lens");
        ASPHERICAL=material("aspheric_lens");
    }

    private static Item material(String path) {
        var id=CameraEquipment.id(path);
        if (BuiltInRegistries.ITEM.containsKey(id)) return BuiltInRegistries.ITEM.getValue(id);
        return Registry.register(BuiltInRegistries.ITEM,id,new Item(new Item.Properties().setId(ResourceKey.create(Registries.ITEM,id))));
    }

    private OpticalMaterials() {}
}
