package dev.physicalcamera.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.physicalcamera.HdLensBakedModel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(InventoryScreen.class)
abstract class HdInventoryPortraitMixin {
    @WrapMethod(method = "renderEntityInInventory")
    private static void physicalCamera$portrait(GuiGraphics graphics, float x, float y, float size,
            Vector3f offset, Quaternionf rotation, Quaternionf head, LivingEntity entity, Operation<Void> draw) {
        HdLensBakedModel.drawInventoryPortrait(() -> draw.call(graphics,x,y,size,offset,rotation,head,entity));
    }
}
