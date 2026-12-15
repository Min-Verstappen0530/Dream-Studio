package dev.physicalcamera;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

final class CoatedLensItems {
    private static final String TEXT = "item.physical_camera.coated_lens.";
    private static final List<Lens> LENSES = List.of(
            new Lens("coated_optical_lens", "spherical", "optical"),
            new Lens("coated_ed_lens", "spherical", "ed"),
            new Lens("coated_super_ed_lens", "spherical", "super_ed"),
            new Lens("coated_aspheric_lens", "aspheric", ""),
            new Lens("coated_aspheric_ed_lens", "aspheric", "ed"),
            new Lens("coated_aspheric_super_ed_lens", "aspheric", "super_ed"),
            new Lens("coated_fluorite_lens", "calcium", "fluoride"),
            new Lens("coated_sr_lens", "spherical", "sr"),
            new Lens("coated_aspheric_sr_lens", "aspheric", "sr"));

    private CoatedLensItems() {}

    static List<Item> register() {
        var lore = new ItemLore(List.of(Component.translatable(TEXT + "status")
                .withStyle(Style.EMPTY.withColor(0xA4BACD).withItalic(false))));
        List<Item> items = new ArrayList<>(LENSES.size());
        for (Lens lens : LENSES) {
            var key = ResourceKey.create(Registries.ITEM, CameraEquipment.id(lens.id()));
            var properties = new Item.Properties().setId(key).component(DataComponents.LORE, lore);
            items.add(Registry.register(BuiltInRegistries.ITEM, key, new CoatedLens(properties, lens.name())));
        }
        return List.copyOf(items);
    }

    private static final class CoatedLens extends Item {
        private final Component coloredName;

        CoatedLens(Properties properties, Component coloredName) {
            super(properties);
            this.coloredName = coloredName;
        }

        @Override public Component getName(ItemStack stack) {
            Component name = super.getName(stack);
            if (name.getContents() instanceof TranslatableContents translation
                    && translation.getKey().equals(getDescriptionId())) {
                return coloredName;
            }
            return name;
        }
    }

    private record Lens(String id, String kind, String grade) {
        Component name() {
            var profile = Component.translatable(TEXT + kind).withColor(0x83E8DE);
            var lensPrefix = Component.translatable(TEXT + "lens_prefix")
                    .withColor(grade.isEmpty() ? 0xA89CFF : 0xB59DFF);
            var lensSuffix = Component.translatable(TEXT + "lens_suffix").withColor(0xECC3F7);
            if (grade.isEmpty()) {
                return Component.translatable(TEXT + "name", profile, lensPrefix, lensSuffix);
            }
            var material = Component.translatable(TEXT + grade).withColor(0x88BFFF);
            return Component.translatable(TEXT + "graded_name", profile, material, lensPrefix, lensSuffix);
        }
    }
}
