package dev.physicalcamera;

import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.Container;
import net.minecraft.world.item.*;
import net.minecraft.world.item.alchemy.Potions;

final class MetallurgyCharge {
    private record Ingredient(Item item, int amount) {}
    private static final List<Ingredient> RECIPE = List.of(
            new Ingredient(Items.NETHERITE_SCRAP,5), new Ingredient(Items.GOLD_INGOT,2),
            new Ingredient(Items.LAPIS_LAZULI,2), new Ingredient(Items.REDSTONE,2));
    static final int YIELD = 8;

    static boolean accepts(ItemStack stack) {
        return RECIPE.stream().anyMatch(ingredient -> stack.is(ingredient.item()));
    }
    static boolean isHarming(ItemStack stack) {
        if (!stack.is(Items.POTION)) return false;
        var contents = stack.get(DataComponents.POTION_CONTENTS);
        return contents != null && (contents.is(Potions.HARMING) || contents.is(Potions.STRONG_HARMING));
    }
    static boolean available(Container inventory) {
        for (var ingredient : RECIPE) {
            int total = 0;
            for (int i=0; i<MetallurgyMenu.INPUTS; i++) {
                ItemStack stack = inventory.getItem(i);
                if (stack.is(ingredient.item())) total += stack.getCount();
            }
            if (total < ingredient.amount()) return false;
        }
        return true;
    }
    static void consume(Container inventory) {
        for (var ingredient : RECIPE) {
            int needed = ingredient.amount();
            for (int i=0; i<MetallurgyMenu.INPUTS && needed>0; i++) {
                if (inventory.getItem(i).is(ingredient.item()))
                    needed -= inventory.removeItem(i,needed).getCount();
            }
        }
    }
    static boolean hasOutputSpace(ItemStack stack) {
        return stack.isEmpty() || (ItemStack.isSameItemSameComponents(stack,new ItemStack(CoatingMaterials.oxide))
                && stack.getCount() <= stack.getMaxStackSize()-YIELD);
    }
}
