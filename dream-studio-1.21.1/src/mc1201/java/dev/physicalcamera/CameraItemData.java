package dev.physicalcamera;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.Level;

final class CameraItemData {
    private static final String MODEL = "CustomModelData";
    // Keep the lens tag used by the existing 1.20.1 v1.0.2 release.
    private static final String LENS = "FittedLens";

    private CameraItemData() {}

    static int model(ItemStack stack) {
        var tag = stack.getTag();
        return tag == null ? 0 : tag.getInt(MODEL);
    }

    static void setModel(ItemStack stack, int model) {
        if (model != 0) stack.getOrCreateTag().putInt(MODEL, model);
        else removeTag(stack, MODEL);
    }

    static ItemStack lens(ItemStack stack) {
        var nested = stack.getTagElement(LENS);
        return nested == null ? ItemStack.EMPTY : ItemStack.of(nested);
    }

    static void setLens(ItemStack stack, ItemStack lens) {
        if (lens.isEmpty()) removeTag(stack, LENS);
        else stack.getOrCreateTag().put(LENS, lens.save(new CompoundTag()));
    }

    private static void removeTag(ItemStack stack, String name) {
        var tag = stack.getTag();
        if (tag == null) return;
        tag.remove(name);
        if (tag.isEmpty()) stack.setTag(null);
    }

    static Item item(Item.Properties properties, Component name, Component tooltip) {
        return new Item(properties) {
            @Override public Component getName(ItemStack stack) {
                return name == null ? super.getName(stack) : name;
            }

            @Override public void appendHoverText(ItemStack stack, Level level,
                                                  List<Component> lines, TooltipFlag flag) {
                super.appendHoverText(stack, level, lines, flag);
                lines.add(tooltip);
            }
        };
    }

    static boolean same(ItemStack first, ItemStack second) {
        return ItemStack.isSameItemSameTags(first, second);
    }

    static ItemStack copyAs(ItemStack stack, Item item) {
        var copy = new ItemStack(item);
        if (stack.hasTag()) copy.setTag(stack.getTag().copy());
        return copy;
    }

    static boolean hasHarmingPotion(ItemStack stack) {
        var potion = PotionUtils.getPotion(stack);
        return potion == Potions.HARMING || potion == Potions.STRONG_HARMING;
    }

    static ItemStack harmingPotion() {
        return PotionUtils.setPotion(new ItemStack(Items.POTION), Potions.HARMING);
    }

    static CompoundTag readPhoto(ItemStack stack) {
        var tag = stack.getTag();
        return tag == null ? new CompoundTag() : tag.copy();
    }

    static void writePhoto(ItemStack stack, CompoundTag photo) {
        stack.setTag(photo.copy());
    }
}
