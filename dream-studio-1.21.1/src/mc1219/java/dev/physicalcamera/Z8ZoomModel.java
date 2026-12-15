package dev.physicalcamera;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

public final class Z8ZoomModel {
    private static final ItemStack BODY = component(11);
    private static final ItemStack OUTER = component(12);
    private static final ItemStack FRONT = component(13);
    private static final ItemStack LONG_FIXED = component(14);
    private static final ItemStack LONG_FRONT = component(15);
    private static final ItemStack ULTRAWIDE = component(CameraEquipment.ULTRAWIDE_MODEL);
    private static final ItemStack ULTRAWIDE_HD = component(CameraEquipment.ULTRAWIDE_HD_MODEL);
    private static final ItemStack STANDARD_HD = component(CameraEquipment.STANDARD_HD_MODEL);
    private static final ItemStack HD_FIXED = component(CameraEquipment.STANDARD_HD_FIXED);
    private static final ItemStack HD_FRONT = component(CameraEquipment.STANDARD_HD_FRONT);
    private static final ItemStack HD_SLEEVE = component(CameraEquipment.STANDARD_HD_SLEEVE);
    private static final ItemStack LONG_HD = component(CameraEquipment.LONG_HD_MODEL);
    private static final ItemStack LONG_HD_FIXED = component(CameraEquipment.LONG_HD_FIXED);
    private static final ItemStack LONG_HD_FRONT = component(CameraEquipment.LONG_HD_FRONT);
    private static final ItemStack SUPERTELE_HD = component(CameraEquipment.SUPERTELE_HD_MODEL);
    private static final ItemStack SUPERTELE_HD_TC = component(CameraEquipment.SUPERTELE_HD_TC);
    private static final ItemStack HASSEL_FIXED = component(new ItemStack(CameraEquipment.mediumBody),CameraEquipment.XCD_FIXED);
    private static final ItemStack HASSEL_FRONT = component(new ItemStack(CameraEquipment.mediumBody),CameraEquipment.XCD_FRONT);
    private static final ItemStack NOCT = component(CameraEquipment.NOCT_MODEL);
    private static final ItemStack SUPERTELE = component(CameraEquipment.SUPERTELE_MODEL);
    private static final ItemStack SUPERTELE_TC = component(CameraEquipment.SUPERTELE_TC_MODEL);

    private Z8ZoomModel() {}

    static double outerTravel(double zoom) { return 3.15*zoom; }
    static double frontTravel(double zoom) { return 4.90*zoom; }

    public static void submit(PoseStack pose, SubmitNodeCollector collector, int light, ItemStack held, int initialFocal, double zoom) {
        if (CameraEquipment.hasHdLens(held)) {
            switch (CameraEquipment.lensType(CameraEquipment.fittedLens(held))) {
                case Z14_24 -> submit(held,ULTRAWIDE_HD,0,pose,collector,light);
                case Z100_400 -> {
                    if (zoom == 0) submit(held,LONG_HD,0,pose,collector,light);
                    else {
                        submit(held,LONG_HD_FIXED,0,pose,collector,light);
                        submit(held,LONG_HD_FRONT,frontTravel(zoom),pose,collector,light);
                    }
                }
                case Z600_TC -> submit(held,zoom >= .5 ? SUPERTELE_HD_TC : SUPERTELE_HD,0,pose,collector,light);
                default -> {
                    if (zoom == 0) submit(held,STANDARD_HD,0,pose,collector,light);
                    else {
                        submit(held,HD_FIXED,0,pose,collector,light);
                        submit(held,HD_SLEEVE,outerTravel(zoom),pose,collector,light);
                        submit(held,HD_FRONT,frontTravel(zoom),pose,collector,light);
                    }
                }
            }
            return;
        }
        if (initialFocal == ZoomLens.XCD35_100.wide) {
            submit(held,HASSEL_FIXED,0,pose,collector,light);
            submit(held,HASSEL_FRONT,4*zoom,pose,collector,light);
            return;
        }
        if (initialFocal == ZoomLens.Z14_24.wide) {
            submit(held,ULTRAWIDE,0,pose,collector,light);
            return;
        }
        if (initialFocal == ZoomLens.Z600_TC.wide) {
            submit(held,zoom >= .5 ? SUPERTELE_TC : SUPERTELE,0,pose,collector,light);
            return;
        }
        if (initialFocal == ZoomLens.Z100_400.wide) {
            submit(held,LONG_FIXED,0,pose,collector,light);
            submit(held,LONG_FRONT,4.90*zoom,pose,collector,light);
            return;
        }
        if (initialFocal == ZoomLens.Z58_NOCT.wide) {
            submit(held,NOCT,0,pose,collector,light);
            return;
        }
        submit(held,BODY,0,pose,collector,light);
        submit(held,OUTER,outerTravel(zoom),pose,collector,light);
        submit(held,FRONT,frontTravel(zoom),pose,collector,light);
    }

    private static final java.util.Map<Integer,ItemStack> hdParts=new java.util.HashMap<>();
    private static void submit(ItemStack held,ItemStack part, double travel, PoseStack pose, SubmitNodeCollector collector, int light) {
        if(held.is(CameraEquipment.bodyHd)) {
            int model=CameraItemData.model(part);
            if(model!=0) part=hdParts.computeIfAbsent(model,id->component(new ItemStack(CameraEquipment.bodyHd),id));
        }
        var client = Minecraft.getInstance();
        pose.pushPose();
        pose.translate(0,0,-travel/16);
        var item = new net.minecraft.client.renderer.item.ItemStackRenderState();
        client.getItemModelResolver().updateForTopItem(item, part, ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, client.level, client.player, 0);
        item.submit(pose, collector, light, OverlayTexture.NO_OVERLAY, 0);
        pose.popPose();
    }

    private static ItemStack component(int model) {
        return component(new ItemStack(CameraEquipment.body),model);
    }

    private static ItemStack component(ItemStack part,int model) {
        CameraEquipment.setModel(part,model);
        return part;
    }
}
