package dev.physicalcamera;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class Z8ZoomModel {
    private static final ItemStack BODY = component("z8_zoom_body");
    private static final ItemStack OUTER = component("z8_zoom_outer");
    private static final ItemStack FRONT = component("z8_zoom_front");
    private static final ItemStack STANDARD_WIDE = component(CameraEquipment.MOUNTED_MODEL);
    private static final ItemStack STANDARD_TELE = component(CameraEquipment.EXTENDED_MODEL);
    private static final ItemStack LONG_FIXED = component("z8_100_400_fixed");
    private static final ItemStack LONG_FRONT = component("z8_100_400_front");
    private static final ItemStack LONG_WIDE = component(CameraEquipment.LONG_MODEL);
    private static final ItemStack LONG_TELE = component(CameraEquipment.LONG_EXTENDED_MODEL);
    private static final ItemStack NOCT = component("nikon_z8_z58_noct");
    private static final ItemStack ULTRAWIDE = component(CameraEquipment.ULTRAWIDE_MODEL);
    private static final ItemStack ULTRAWIDE_HD = component(CameraEquipment.ULTRAWIDE_HD_MODEL);
    private static final ItemStack STANDARD_HD = component(CameraEquipment.STANDARD_HD_MODEL);
    private static final ItemStack HD_FIXED = component("z8_z24_hd_fixed");
    private static final ItemStack HD_FRONT = component("z8_z24_hd_front");
    private static final ItemStack HD_SLEEVE = component("z8_z24_hd_sleeve");
    private static final ItemStack LONG_HD = component(CameraEquipment.LONG_HD_MODEL);
    private static final ItemStack LONG_HD_FIXED = component("z8_z100_hd_fixed");
    private static final ItemStack LONG_HD_FRONT = component("z8_z100_hd_front");
    private static final ItemStack SUPERTELE_HD = component(CameraEquipment.SUPERTELE_HD_MODEL);
    private static final ItemStack SUPERTELE_HD_TC = component("nikon_z8_z600_hd_tc");
    private static final ItemStack HASSEL_FIXED = component("x2d_ii_xcd_fixed");
    private static final ItemStack HASSEL_FRONT = component("x2d_ii_xcd_front");
    private static final ItemStack SUPERTELE = component(CameraEquipment.SUPERTELE_MODEL);
    private static final ItemStack SUPERTELE_TC = component(CameraEquipment.SUPERTELE_TC_MODEL);
    private static final ItemStack HD_BODY = component(CameraEquipment.HD_BODY_MODEL);
    private static final ItemStack HD_BODY_STANDARD_FIXED = component("z8_hd_lens_z8_zoom_body");
    private static final ItemStack HD_BODY_LONG_FIXED = component("z8_hd_lens_z8_100_400_fixed");
    private static final ItemStack HD_BODY_LONG_FRONT = component("z8_hd_lens_z8_100_400_front");
    private static final ItemStack HD_BODY_STANDARD_TELE = component(CameraEquipment.withHdBody(CameraEquipment.EXTENDED_MODEL));
    private static final ItemStack HD_BODY_LONG_TELE = component(CameraEquipment.withHdBody(CameraEquipment.LONG_EXTENDED_MODEL));
    private static final ItemStack HD_BODY_STANDARD_HD_FIXED = component("z8_hd_lens_z8_z24_hd_fixed");
    private static final ItemStack HD_BODY_LONG_HD_FIXED = component("z8_hd_lens_z8_z100_hd_fixed");
    private static final ItemStack HD_BODY_SUPERTELE_TC = component(CameraEquipment.withHdBody(CameraEquipment.SUPERTELE_TC_MODEL));
    private static final ItemStack HD_BODY_SUPERTELE_HD_TC = component("nikon_z8_hd_z600_hd_tc");

    private Z8ZoomModel() {}

    static double outerTravel(double zoom) { return 3.15*zoom; }
    static double frontTravel(double zoom) { return 4.90*zoom; }

    public static void submit(PoseStack pose, SubmitNodeCollector collector, int light, ItemStack held, int initialFocal, double zoom) {
        if (CameraEquipment.isHdBody(held)) {
            submitHdBody(pose,collector,light,held,initialFocal,zoom);
            return;
        }
        if (CameraEquipment.hasHdLens(held)) {
            switch (CameraEquipment.lensType(CameraEquipment.fittedLens(held))) {
                case Z14_24 -> submit(ULTRAWIDE_HD,0,pose,collector,light);
                case Z100_400 -> {
                    if (zoom == 0) submit(LONG_HD,0,pose,collector,light);
                    else {
                        submit(LONG_HD_FIXED,0,pose,collector,light);
                        submit(LONG_HD_FRONT,frontTravel(zoom),pose,collector,light);
                    }
                }
                case Z600_TC -> submit(zoom >= .5 ? SUPERTELE_HD_TC : SUPERTELE_HD,0,pose,collector,light);
                default -> {
                    if (zoom == 0) submit(STANDARD_HD,0,pose,collector,light);
                    else {
                        submit(HD_FIXED,0,pose,collector,light);
                        submit(HD_SLEEVE,outerTravel(zoom),pose,collector,light);
                        submit(HD_FRONT,frontTravel(zoom),pose,collector,light);
                    }
                }
            }
            return;
        }
        if (initialFocal == ZoomLens.XCD35_100.wide) {
            submit(HASSEL_FIXED,0,pose,collector,light);
            submit(HASSEL_FRONT,4*zoom,pose,collector,light);
            return;
        }
        if (initialFocal == ZoomLens.Z14_24.wide) {
            submit(ULTRAWIDE,0,pose,collector,light);
            return;
        }
        if (initialFocal == ZoomLens.Z600_TC.wide) {
            submit(zoom >= .5 ? SUPERTELE_TC : SUPERTELE,0,pose,collector,light);
            return;
        }
        if (initialFocal == ZoomLens.Z100_400.wide) {
            if (zoom == 0 || zoom == 1) submit(zoom == 0 ? LONG_WIDE : LONG_TELE,0,pose,collector,light);
            else {
                submit(LONG_FIXED,0,pose,collector,light);
                submit(LONG_FRONT,frontTravel(zoom),pose,collector,light);
            }
            return;
        }
        if (initialFocal == ZoomLens.Z58_NOCT.wide) {
            submit(NOCT,0,pose,collector,light);
            return;
        }
        if (zoom == 0 || zoom == 1) {
            submit(zoom == 0 ? STANDARD_WIDE : STANDARD_TELE,0,pose,collector,light);
            return;
        }
        submit(BODY,0,pose,collector,light);
        submit(OUTER,outerTravel(zoom),pose,collector,light);
        submit(FRONT,frontTravel(zoom),pose,collector,light);
    }

    private static void submitHdBody(PoseStack pose, SubmitNodeCollector collector, int light, ItemStack held,
                                     int focal, double zoom) {
        boolean hdLens = CameraEquipment.hasHdLens(held);
        if (!hdLens && zoom == 1 && focal == ZoomLens.Z24_120.wide) {
            submit(HD_BODY_STANDARD_TELE,0,pose,collector,light);
        } else if (!hdLens && zoom == 1 && focal == ZoomLens.Z100_400.wide) {
            submit(HD_BODY_LONG_TELE,0,pose,collector,light);
        } else if (focal == ZoomLens.Z24_120.wide && zoom != 0) {
            submit(HD_BODY,0,pose,collector,light);
            submit(hdLens ? HD_BODY_STANDARD_HD_FIXED : HD_BODY_STANDARD_FIXED,0,pose,collector,light);
            submit(hdLens ? HD_SLEEVE : OUTER,outerTravel(zoom),pose,collector,light);
            submit(hdLens ? HD_FRONT : FRONT,frontTravel(zoom),pose,collector,light);
        } else if (focal == ZoomLens.Z100_400.wide && zoom != 0) {
            submit(HD_BODY,0,pose,collector,light);
            submit(hdLens ? HD_BODY_LONG_HD_FIXED : HD_BODY_LONG_FIXED,0,pose,collector,light);
            submit(hdLens ? LONG_HD_FRONT : HD_BODY_LONG_FRONT,frontTravel(zoom),pose,collector,light);
        } else if (focal == ZoomLens.Z600_TC.wide && zoom >= .5) {
            submit(hdLens ? HD_BODY_SUPERTELE_HD_TC : HD_BODY_SUPERTELE_TC,0,pose,collector,light);
        } else {
            submit(held,0,pose,collector,light);
        }
    }

    private static void submit(ItemStack part, double travel, PoseStack pose, SubmitNodeCollector collector, int light) {
        var client = Minecraft.getInstance();
        var state = new ItemStackRenderState();
        client.getItemModelResolver().updateForLiving(state,part,ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,client.player);
        pose.pushPose();
        pose.translate(0,0,-travel/16);
        state.submit(pose,collector,light,OverlayTexture.NO_OVERLAY,0);
        pose.popPose();
    }

    private static ItemStack component(String path) {
        return component(CameraEquipment.id(path));
    }

    private static ItemStack component(Identifier model) {
        var stack = new ItemStack(Items.STICK);
        stack.set(DataComponents.ITEM_MODEL,model);
        return stack;
    }
}
