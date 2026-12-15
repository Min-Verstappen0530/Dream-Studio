package dev.physicalcamera;

import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.ItemLore;

final class CameraItemData {
    private CameraItemData() {}

    static int model(ItemStack stack) {
        var model = stack.get(DataComponents.CUSTOM_MODEL_DATA);
        Float value = model == null ? null : model.getFloat(0);
        return value == null ? 0 : value.intValue();
    }

    static void setModel(ItemStack stack, int model) {
        if (model == 0) stack.remove(DataComponents.CUSTOM_MODEL_DATA);
        else stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of((float) model), List.of(), List.of(), List.of()));
    }

    static ItemStack lens(ItemStack stack) {
        var contents = stack.get(DataComponents.CONTAINER);
        return contents == null ? ItemStack.EMPTY : contents.copyOne();
    }

    static void setLens(ItemStack stack, ItemStack lens) {
        if (lens.isEmpty()) stack.remove(DataComponents.CONTAINER);
        else stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(lens)));
    }

    static Item item(Item.Properties properties, Component name, Component tooltip) {
        if (name != null) properties.component(DataComponents.ITEM_NAME, name);
        return new Item(properties.component(DataComponents.LORE, new ItemLore(List.of(tooltip))));
    }

    static boolean same(ItemStack first, ItemStack second) {
        return ItemStack.isSameItemSameComponents(first, second);
    }

    static ItemStack copyAs(ItemStack stack, Item item) {
        return stack.transmuteCopy(item, 1);
    }

    static boolean hasHarmingPotion(ItemStack stack) {
        var potion = stack.get(DataComponents.POTION_CONTENTS);
        return potion != null && (potion.is(Potions.HARMING) || potion.is(Potions.STRONG_HARMING));
    }

    static ItemStack harmingPotion() {
        return PotionContents.createItemStack(Items.POTION, Potions.HARMING);
    }

    static CompoundTag readPhoto(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? new CompoundTag() : data.copyTag();
    }

    static void writePhoto(ItemStack stack, CompoundTag photo) {
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(photo));
    }
}
