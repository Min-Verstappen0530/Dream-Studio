package dev.physicalcamera;

import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;

final class FrameMountRecipe extends CustomRecipe {
    FrameMountRecipe(ResourceLocation id, CraftingBookCategory category) { super(id, category); }
    @Override public boolean canCraftInDimensions(int width,int height) { return width*height>=2; }
    @Override public boolean matches(CraftingContainer input,Level level) {
        if (input.getItems().stream().filter(stack -> !stack.isEmpty()).count() != 2) return false;
        boolean photo=false,frame=false;
        for (ItemStack stack : input.getItems()) {
            if (stack.is(PrinterBlock.photo)) {
                int bytes=PrinterPhoto.pixels(stack).length;
                photo=bytes>0 && bytes<=PrinterPhoto.LIMIT;
            } else if (PhotoFrames.emptySize(stack)!=null) frame=true;
        }
        return photo && frame;
    }
    @Override public ItemStack assemble(CraftingContainer input,RegistryAccess registry) {
        ItemStack photo=ItemStack.EMPTY;
        PhotoFrames size=null;
        for (ItemStack stack : input.getItems()) {
            if (stack.is(PrinterBlock.photo)) photo=stack;
            else if (!stack.isEmpty()) size=PhotoFrames.emptySize(stack);
        }
        return size==null || photo.isEmpty() ? ItemStack.EMPTY : CameraItemData.copyAs(photo,size.filled);
    }
    @Override public RecipeSerializer<FrameMountRecipe> getSerializer() { return PhotoFrames.serializer; }
}
