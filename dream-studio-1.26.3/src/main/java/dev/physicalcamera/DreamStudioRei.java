package dev.physicalcamera;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import me.shedaniel.math.Point;
import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.gui.Renderer;
import me.shedaniel.rei.api.client.gui.widgets.Widget;
import me.shedaniel.rei.api.client.gui.widgets.Widgets;
import me.shedaniel.rei.api.client.plugins.REIClientPlugin;
import me.shedaniel.rei.api.client.registry.category.CategoryRegistry;
import me.shedaniel.rei.api.client.registry.display.DisplayCategory;
import me.shedaniel.rei.api.client.registry.display.DisplayRegistry;
import me.shedaniel.rei.api.common.category.CategoryIdentifier;
import me.shedaniel.rei.api.common.display.Display;
import me.shedaniel.rei.api.common.display.DisplaySerializer;
import me.shedaniel.rei.api.common.entry.EntryIngredient;
import me.shedaniel.rei.api.common.util.EntryIngredients;
import me.shedaniel.rei.api.common.util.EntryStacks;
import me.shedaniel.rei.plugin.common.displays.crafting.DefaultCustomShapelessDisplay;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

public final class DreamStudioRei implements REIClientPlugin {
    @Override public void registerCategories(CategoryRegistry registry) {
        for (var station : WorkstationRecipe.Station.values()) {
            var category = new Category(station);
            registry.add(category);
            registry.addWorkstations(category.getCategoryIdentifier(),EntryStacks.of(station.item));
            registry.removePlusButton(category.getCategoryIdentifier());
        }
    }

    @Override public void registerDisplays(DisplayRegistry registry) {
        for (var recipe : WorkstationRecipe.all()) registry.add(new Page(recipe));
        for (var frame : PhotoFrames.values()) {
            var inputs = List.of(EntryIngredients.of(frame.empty),EntryIngredients.of(PrinterBlock.photo));
            var outputs = List.of(EntryIngredients.of(frame.filled));
            registry.add(new DefaultCustomShapelessDisplay(inputs,outputs,Optional.empty()));
        }
    }

    private static CategoryIdentifier<Page> id(WorkstationRecipe.Station station) {
        return CategoryIdentifier.of(BuiltInRegistries.ITEM.getKey(station.item));
    }

    private record Page(WorkstationRecipe recipe) implements Display {
        @Override public List<EntryIngredient> getInputEntries() {
            return recipe.parts().stream().filter(part -> !part.isEmpty()).map(EntryIngredients::of).toList();
        }
        @Override public List<EntryIngredient> getOutputEntries() { return List.of(EntryIngredients.of(recipe.result())); }
        @Override public CategoryIdentifier<?> getCategoryIdentifier() { return id(recipe.station()); }
        @Override public Optional<Identifier> getDisplayLocation() { return Optional.empty(); }
        @Override public DisplaySerializer<?> getSerializer() { return null; }
    }

    private record Category(WorkstationRecipe.Station station) implements DisplayCategory<Page> {
        @Override public CategoryIdentifier<Page> getCategoryIdentifier() { return id(station); }
        @Override public Component getTitle() { return new ItemStack(station.item).getHoverName(); }
        @Override public Renderer getIcon() { return EntryStacks.of(station.item); }
        @Override public int getDisplayWidth(Page page) { return station.width+4; }
        @Override public int getDisplayHeight() { return station.height+4; }
        @Override public int getMaximumDisplaysPerPage() { return 1; }

        @Override public List<Widget> setupDisplay(Page page,Rectangle bounds) {
            int x=bounds.x+2, y=bounds.y+2;
            var recipe = page.recipe();
            List<Widget> widgets = new ArrayList<>();
            widgets.add(Widgets.createDrawableWidget((graphics,mx,my,delta) -> WorkstationRecipePreview.draw(graphics,recipe,x,y)));
            for (int i=0; i<recipe.parts().size(); i++) {
                var part = recipe.parts().get(i);
                if (part.isEmpty()) continue;
                var position = recipe.input(i);
                widgets.add(Widgets.createSlot(new Point(x+position.x(),y+position.y())).disableBackground()
                        .entry(EntryStacks.of(part)).markInput());
            }
            var output = station.output;
            widgets.add(Widgets.createSlot(new Point(x+output.x(),y+output.y())).disableBackground()
                    .entry(EntryStacks.of(recipe.result())).markOutput());
            return widgets;
        }
    }
}
