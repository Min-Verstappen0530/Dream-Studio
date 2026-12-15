package dev.physicalcamera;

import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;

final class FrameMountRecipe extends CustomRecipe {
    FrameMountRecipe(CraftingBookCategory category) { super(category); }
    @Override public boolean canCraftInDimensions(int width,int height) { return width*height>=2; }
    @Override public boolean matches(CraftingInput input,Level level) {
        if (input.ingredientCount()!=2) return false;
        boolean photo=false,frame=false;
        for (ItemStack stack : input.items()) {
            if (stack.is(PrinterBlock.photo)) {
                int bytes=PrinterPhoto.pixels(stack).length;
                photo=bytes>0 && bytes<=PrinterPhoto.LIMIT;
            } else if (PhotoFrames.emptySize(stack)!=null) frame=true;
        }
        return photo && frame;
    }
    @Override public ItemStack assemble(CraftingInput input,HolderLookup.Provider registry) {
        ItemStack photo=ItemStack.EMPTY;
        PhotoFrames size=null;
        for (ItemStack stack : input.items()) {
            if (stack.is(PrinterBlock.photo)) photo=stack;
            else if (!stack.isEmpty()) size=PhotoFrames.emptySize(stack);
        }
        return size==null || photo.isEmpty() ? ItemStack.EMPTY : CameraItemData.copyAs(photo,size.filled);
    }
    @Override public RecipeSerializer<FrameMountRecipe> getSerializer() { return PhotoFrames.serializer; }
}
