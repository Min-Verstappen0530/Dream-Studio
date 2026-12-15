package dev.physicalcamera;

import java.util.Map;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.*;

final class CastingMaterials {
    static Item mold;
    private static Map<Item,Item> products;
    static void register() {
        var key=ResourceKey.create(Registries.ITEM,CameraEquipment.id("aspheric_lens_mold"));
        mold=Registry.register(BuiltInRegistries.ITEM,key,new Item(new Item.Properties().setId(key).durability(100)));
        products=Map.of(GlassMaterials.OPTICAL,OpticalMaterials.ASPHERICAL,
                GlassMaterials.ED,lens("aspheric_ed_lens"),
                GlassMaterials.SUPER_ED,lens("aspheric_super_ed_lens"),
                GlassMaterials.SR,OpticalMaterials.ASPHERICAL_SR);
    }
    private static Item lens(String id) {
        return BuiltInRegistries.ITEM.getValue(CameraEquipment.id(id));
    }
    static Item output(ItemStack stack) { return stack.isEmpty() ? null : products.get(stack.getItem()); }
    static boolean usableMold(ItemStack stack) {
        return stack.is(mold) && stack.getDamageValue()<100;
    }
}
