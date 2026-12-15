package dev.physicalcamera;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.*;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;

enum PhotoFrames {
    SMALL("small",2,1), MEDIUM("medium",3,2), LARGE("large",4,3);
    final String name;
    final int width,height;
    Item empty,filled;
    PhotoFrames(String name,int width,int height) { this.name=name; this.width=width; this.height=height; }
    static EntityType<WallPhoto> entityType;
    static RecipeSerializer<FrameMountRecipe> serializer;

    static void register() {
        for (var size : values()) {
            size.empty=size.registerItem(false);
            size.filled=size.registerItem(true);
        }
        var id=CameraEquipment.id("wall_photo");
        var key=ResourceKey.create(Registries.ENTITY_TYPE,id);
        entityType=Registry.register(BuiltInRegistries.ENTITY_TYPE,key,EntityType.Builder.<WallPhoto>of(WallPhoto::new,MobCategory.MISC)
                .sized(.5f,.5f).clientTrackingRange(10).updateInterval(Integer.MAX_VALUE).build(key));
        serializer=Registry.register(BuiltInRegistries.RECIPE_SERIALIZER,CameraEquipment.id("mount_photo"),new RecipeSerializer<>(MapCodec.unit(FrameMountRecipe::new),StreamCodec.unit(new FrameMountRecipe())));
    }
    private Item registerItem(boolean mounted) {
        var key=ResourceKey.create(Registries.ITEM,CameraEquipment.id((mounted ? "framed_photo_" : "photo_frame_")+name));
        var props=new Item.Properties().setId(key);
        return Registry.register(BuiltInRegistries.ITEM,key,mounted ? new WallPhotoItem(props.stacksTo(1),this) : new Item(props));
    }
    static PhotoFrames emptySize(ItemStack stack) {
        for (var size:values()) if (stack.is(size.empty)) return size;
        return null;
    }
}
