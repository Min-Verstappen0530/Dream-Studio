package dev.physicalcamera;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class CameraEquipment implements ModInitializer {
    static final int BODY_MODEL = 0;
    static final int MOUNTED_MODEL = 1;
    static final int EXTENDED_MODEL = 2;
    static final int LONG_MODEL = 3;
    static final int NOCT_MODEL = 4;
    static final int SUPERTELE_MODEL = 5;
    static final int SUPERTELE_TC_MODEL = 6;
    static final int ULTRAWIDE_MODEL = 7, XCD_MODEL = 1, XCD_FIXED = 2, XCD_FRONT = 3;
    static final int ULTRAWIDE_HD_MODEL = 8, STANDARD_HD_MODEL = 9;
    static final int STANDARD_HD_FIXED = 16, STANDARD_HD_FRONT = 17, STANDARD_HD_SLEEVE = 18;
    static final int LONG_HD_MODEL = 19, LONG_HD_FIXED = 20, LONG_HD_FRONT = 21;
    static final int SUPERTELE_HD_MODEL = 22, SUPERTELE_HD_TC = 23;
    static Item body, bodyHd, lens, longLens, noct, supertele, ultrawide, standardHd, ultrawideHd, longHd, superteleHd, mediumBody, xcd;
    static MenuType<AssemblyMenu> menu;

    @Override public void onInitialize() {
        body = registerItem("nikon_z8");
        bodyHd = registerHdLens("nikon_z8_hd");
        lens = registerItem("nikkor_z_24_120");
        longLens = registerItem("nikkor_z_100_400");
        noct = registerItem("nikkor_z_58_095_noct");
        supertele = registerItem("nikkor_z_600_tc");
        ultrawide = registerItem("nikkor_z_14_24");
        standardHd = registerHdLens("nikkor_z_24_120_hd");
        ultrawideHd = registerHdLens("nikkor_z_14_24_hd");
        longHd = registerHdLens("nikkor_z_100_400_hd");
        superteleHd = registerHdLens("nikkor_z_600_tc_hd");
        mediumBody = registerItem("hasselblad_x2d_ii");
        xcd = registerItem("hasselblad_xcd_35_100e");
        Registry.register(BuiltInRegistries.ITEM, id("fluorite_lens"),
                new Item(new Item.Properties().setId(ResourceKey.create(Registries.ITEM,id("fluorite_lens")))));
        var coatedLenses = CoatedLensItems.register();
        OpticalWorkbench.register(coatedLenses);
        GlassFurnaceBlock.register();
        CoatingBlock.register();
        GrindingBlock.register();
        MetallurgyBlock.register();
        PrinterBlock.register();
        PhotoFrames.register();
        CastingBlock.register();
        GrowthBlock.register();
        CncBlock.register();
        ElectronicsBlock.register();
        BodyAssemblyBlock.register();
        PrinterNetwork.register();
        CameraAlbumPacket.register();
        menu = Registry.register(BuiltInRegistries.MENU,id("assembly"),MenuOpening.slot(AssemblyMenu::new));
        ResourceKey<CreativeModeTab> tab = ResourceKey.create(Registries.CREATIVE_MODE_TAB,id("equipment"));
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB,tab,FabricItemGroup.builder()
                .title(Component.translatable("itemGroup.physical_camera.equipment"))
                .icon(() -> displayBody(true)).displayItems((parameters, output) -> {
                    for (var equipment : List.of(GrowthBlock.ITEM, MetallurgyBlock.ITEM, GlassFurnaceBlock.ITEM,
                            ElectronicsBlock.ITEM, CncBlock.ITEM, CastingBlock.ITEM, GrindingBlock.ITEM,
                            CoatingBlock.ITEM, OpticalWorkbench.ITEM, BodyAssemblyBlock.ITEM, PrinterBlock.ITEM)) {
                        output.accept(equipment);
                    }

                    for (var material : List.of(GlassMaterials.QUARTZ, GrindingMaterials.crystal, CoatingMaterials.oxide,
                            GlassMaterials.OPTICAL, GlassMaterials.ED, GlassMaterials.SUPER_ED, GlassMaterials.SR,
                            CastingMaterials.mold)) {
                        output.accept(material);
                    }
                    CoatingMaterials.uncoatedLenses().forEach(output::accept);
                    coatedLenses.forEach(output::accept);

                    output.accept(OpticalMaterials.STRUCTURAL);
                    output.accept(OpticalMaterials.ELECTRONIC);
                    output.accept(ElectronicsBlock.fullFrame);
                    output.accept(ElectronicsBlock.mediumFormat);
                    output.accept(PrinterBlock.paper);
                    output.accept(PrinterBlock.pigment);
                    for (var size : PhotoFrames.values()) output.accept(size.empty);

                    for (var camera : List.of(body, bodyHd, mediumBody, ultrawide, ultrawideHd, lens, standardHd,
                            noct, longLens, longHd, supertele, superteleHd, xcd)) {
                        output.accept(camera);
                    }
                }).build());
        CameraPackets.receive(OpenAssembly.TYPE, (payload, player) -> openAssembly(player));
        CameraPosePacket.register();
    }

    static ResourceLocation id(String path) { return java.util.Objects.requireNonNull(ResourceLocation.tryBuild("physical_camera",path)); }

    private static Item registerItem(String path) {
        return Registry.register(BuiltInRegistries.ITEM,id(path),new Item(new Item.Properties().setId(ResourceKey.create(Registries.ITEM,id(path))).stacksTo(1)));
    }

    private static Item registerHdLens(String path) {
        return Registry.register(BuiltInRegistries.ITEM,id(path),CameraItemData.item(
                new Item.Properties().setId(ResourceKey.create(Registries.ITEM,id(path))).stacksTo(1),null,Component.literal("(HD)").withStyle(ChatFormatting.GRAY)));
    }

    public static boolean hasHdLens(ItemStack bodyStack) {
        return isHdLens(fittedLens(bodyStack));
    }

    static boolean isHdLens(ItemStack lensStack) {
        return lensStack.is(ultrawideHd) || lensStack.is(standardHd) || lensStack.is(longHd) || lensStack.is(superteleHd);
    }

    public static boolean usesHdModel(ItemStack stack) {
        if (stack.is(bodyHd) || isHdLens(stack)) return true;
        if (!stack.is(body)) return false;
        int model = CameraItemData.model(stack);
        return switch (model) {
            case ULTRAWIDE_HD_MODEL, STANDARD_HD_MODEL, STANDARD_HD_FIXED, STANDARD_HD_FRONT, STANDARD_HD_SLEEVE,
                 LONG_HD_MODEL, LONG_HD_FIXED, LONG_HD_FRONT, SUPERTELE_HD_MODEL, SUPERTELE_HD_TC -> true;
            default -> false;
        };
    }

    public static int hdRemixVertexLimit(ItemStack stack) {
        if (!usesHdModel(stack)) return 0;
        int model = CameraItemData.model(stack);
        boolean supertelephoto = stack.is(superteleHd) || (stack.is(body) && (model == SUPERTELE_HD_MODEL || model == SUPERTELE_HD_TC));
        return stack.is(bodyHd) ? 6_400_000 : supertelephoto ? 4_400_000 : 3_200_000;
    }

    static ItemStack fittedLens(ItemStack bodyStack) {
        var fitted = CameraItemData.lens(bodyStack);
        return canFit(bodyStack,fitted) ? fitted : ItemStack.EMPTY;
    }

    static boolean isBody(ItemStack stack) { return stack.is(body) || stack.is(bodyHd) || stack.is(mediumBody); }
    static SensorFormat sensor(ItemStack stack) { return stack.is(mediumBody) ? SensorFormat.X2D_II : SensorFormat.Z8_FX; }

    static boolean canFit(ItemStack bodyStack, ItemStack lensStack) {
        var lensType = lensType(lensStack);
        return lensType != null && (lensType == ZoomLens.XCD35_100) == bodyStack.is(mediumBody);
    }

    static ZoomLens lensType(ItemStack stack) {
        if (stack.is(xcd)) return ZoomLens.XCD35_100;
        if (stack.is(ultrawide) || stack.is(ultrawideHd)) return ZoomLens.Z14_24;
        if (stack.is(lens) || stack.is(standardHd)) return ZoomLens.Z24_120;
        if (stack.is(longLens) || stack.is(longHd)) return ZoomLens.Z100_400;
        if (stack.is(supertele) || stack.is(superteleHd)) return ZoomLens.Z600_TC;
        return stack.is(noct) ? ZoomLens.Z58_NOCT : null;
    }

    static void fit(ItemStack bodyStack, ItemStack lensStack) {
        if (!lensStack.isEmpty() && !canFit(bodyStack,lensStack)) return;
        CameraItemData.setLens(bodyStack,lensStack);
        var mounted = lensType(lensStack);
        setModel(bodyStack,mounted == null ? BODY_MODEL : switch (mounted) {
            case Z24_120 -> lensStack.is(standardHd) ? STANDARD_HD_MODEL : MOUNTED_MODEL;
            case Z100_400 -> lensStack.is(longHd) ? LONG_HD_MODEL : LONG_MODEL;
            case Z58_NOCT -> NOCT_MODEL;
            case Z600_TC -> lensStack.is(superteleHd) ? SUPERTELE_HD_MODEL : SUPERTELE_MODEL;
            case Z14_24 -> lensStack.is(ultrawideHd) ? ULTRAWIDE_HD_MODEL : ULTRAWIDE_MODEL;
            case XCD35_100 -> XCD_MODEL;
        });
    }

    static ItemStack displayBody(boolean attached) {
        var stack = new ItemStack(body);
        if (attached) setModel(stack,MOUNTED_MODEL);
        return stack;
    }

    static boolean canAssemble(ItemStack stack) {
        return isBody(stack) || (stack.is(Items.STICK) && legacyFocal(stack) >= 0);
    }

    static int focalOf(ItemStack item) {
        if (CameraEquipment.isBody(item)) {
            var lens = CameraEquipment.lensType(CameraEquipment.fittedLens(item));
            return lens == null ? 0 : lens.wide;
        }
        return CameraEquipment.legacyFocal(item);
    }

    static int legacyFocal(ItemStack stack) {
        int model = CameraItemData.model(stack);
        if (!stack.is(Items.STICK)) return -1;
        return switch (model) {
            case 88000 -> 0;
            case 88001 -> 24;
            case 88002 -> 120;
            default -> -1;
        };
    }

    static void setModel(ItemStack stack, int model) {
        CameraItemData.setModel(stack,model);
    }

    private static void openAssembly(ServerPlayer player) {
        var inventory = player.getInventory();
        int slot = canAssemble(inventory.getSelectedItem()) ? inventory.getSelectedSlot() : Inventory.SLOT_OFFHAND;
        var held = inventory.getItem(slot);
        if (!canAssemble(held) || player.isSpectator() || player.containerMenu != player.inventoryMenu) return;
        if (!isBody(held)) {
            var upgraded = CameraItemData.copyAs(held,body);
            fit(upgraded,legacyFocal(held) > 0 ? new ItemStack(lens) : ItemStack.EMPTY);
            inventory.setItem(slot,upgraded);
            if (held.getCount() > 1) {
                inventory.placeItemBackInInventory(held.copyWithCount(held.getCount()-1));
            }
            player.inventoryMenu.broadcastChanges();
        }
        player.openMenu(new MenuOpening.Slot() {
            @Override public Integer getScreenOpeningData(ServerPlayer target) { return slot; }
            @Override public Component getDisplayName() { return Component.translatable("screen.physical_camera.assembly"); }
            @Override public AbstractContainerMenu createMenu(int id, Inventory inv, Player owner) {
                return new AssemblyMenu(id,inv,slot);
            }
        });
    }

    enum OpenAssembly {
        INSTANCE;
        static final CameraPacket<OpenAssembly> TYPE = new CameraPacket<>(id("open_assembly_v2"),
                buffer -> INSTANCE, (buffer, packet) -> {});
    }
}
