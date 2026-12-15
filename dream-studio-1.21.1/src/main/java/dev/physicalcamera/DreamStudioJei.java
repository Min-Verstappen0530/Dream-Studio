package dev.physicalcamera;

import java.util.List;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

public final class DreamStudioJei implements IModPlugin {
    @Override public ResourceLocation getPluginUid() { return CameraEquipment.id("workstations"); }

    @Override public void registerCategories(IRecipeCategoryRegistration registration) {
        var gui = registration.getJeiHelpers().getGuiHelper();
        for (var station : WorkstationRecipe.Station.values()) {
            registration.addRecipeCategories(new Category(station,gui.createDrawableItemStack(new ItemStack(station.item))));
        }
    }

    @Override public void registerRecipes(IRecipeRegistration registration) {
        List<WorkstationRecipe> recipes = WorkstationRecipe.all();
        for (var station : WorkstationRecipe.Station.values()) {
            registration.addRecipes(type(station), recipes.stream().filter(recipe -> recipe.station()==station).toList());
        }
    }

    @Override public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        for (var station : WorkstationRecipe.Station.values()) registration.addRecipeCatalysts(type(station),station.item);
    }

    static RecipeType<WorkstationRecipe> type(WorkstationRecipe.Station station) {
        return new RecipeType<>(BuiltInRegistries.ITEM.getKey(station.item),WorkstationRecipe.class);
    }

    private record Category(WorkstationRecipe.Station station, IDrawable icon) implements IRecipeCategory<WorkstationRecipe> {
        @Override public RecipeType<WorkstationRecipe> getRecipeType() { return type(station); }
        @Override public Component getTitle() { return new ItemStack(station.item).getHoverName(); }
        @Override public IDrawable getIcon() { return icon; }
        @Override public int getWidth() { return station.width; }
        @Override public int getHeight() { return station.height; }
        @Override public boolean needsRecipeBorder() { return false; }

        @Override public void setRecipe(IRecipeLayoutBuilder layout, WorkstationRecipe recipe, IFocusGroup focuses) {
            for (int i=0; i<recipe.parts().size(); i++) {
                var part = recipe.parts().get(i);
                if (part.isEmpty()) continue;
                var position = recipe.input(i);
                layout.addInputSlot(position.x(),position.y()).addItemStack(part);
            }
            var output = station.output;
            layout.addOutputSlot(output.x(),output.y()).addItemStack(recipe.result());
        }

        @Override public void draw(WorkstationRecipe recipe,IRecipeSlotsView slots,GuiGraphics graphics,double mouseX,double mouseY) {
            WorkstationRecipePreview.draw(graphics,recipe,0,0);
        }
    }
}
