package dev.physicalcamera.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.physicalcamera.HdLensBakedModel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(InventoryScreen.class)
abstract class HdInventoryPortraitMixin {
    @WrapMethod(method = "renderEntityInInventory")
    private static void physicalCamera$portrait(GuiGraphics graphics, int x, int y, int size,
            Quaternionf rotation, Quaternionf head, LivingEntity entity, Operation<Void> draw) {
        HdLensBakedModel.drawInventoryPortrait(() -> draw.call(graphics,x,y,size,rotation,head,entity));
    }
}
