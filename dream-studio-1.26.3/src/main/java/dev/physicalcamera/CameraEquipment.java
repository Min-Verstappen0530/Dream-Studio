package dev.physicalcamera;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.fabricmc.fabric.api.menu.v1.ExtendedMenuProvider;
import net.fabricmc.fabric.api.menu.v1.ExtendedMenuType;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.ItemLore;

public final class CameraEquipment implements ModInitializer {
    static final Identifier BODY_MODEL = id("nikon_z8");
    static final Identifier HD_BODY_MODEL = id("nikon_z8_hd");
    static final Identifier MOUNTED_MODEL = id("nikon_z8_z24_120_24");
    static final Identifier EXTENDED_MODEL = id("nikon_z8_z24_120_120");
    static final Identifier LONG_MODEL = id("nikon_z8_z100_400_100");
    static final Identifier LONG_EXTENDED_MODEL = id("nikon_z8_z100_400_400");
    static final Identifier NOCT_MODEL = id("nikon_z8_z58_noct");
    static final Identifier SUPERTELE_MODEL = id("nikon_z8_z600_600");
    static final Identifier SUPERTELE_TC_MODEL = id("nikon_z8_z600_840");
    static final Identifier ULTRAWIDE_MODEL = id("nikon_z8_z14_24");
    static final Identifier ULTRAWIDE_HD_MODEL = id("nikon_z8_z14_24_hd");
    static final Identifier STANDARD_HD_MODEL = id("nikon_z8_z24_120_hd");
    static final Identifier LONG_HD_MODEL = id("nikon_z8_z100_400_hd");
    static final Identifier SUPERTELE_HD_MODEL = id("nikon_z8_z600_hd");
    static final Identifier HASSEL_BODY_MODEL = id("hasselblad_x2d_ii");
    static final Identifier XCD_MODEL = id("hasselblad_x2d_ii_xcd35_100");
    static Item body, bodyHd, lens, longLens, noct, supertele, ultrawide, standardHd, ultrawideHd, longHd, superteleHd, mediumBody, xcd;
    static ExtendedMenuType<AssemblyMenu,Integer> menu;

    @Override public void onInitialize() {
        body = registerItem("nikon_z8");
        bodyHd = registerHdItem("nikon_z8_hd");
        lens = registerItem("nikkor_z_24_120");
        longLens = registerItem("nikkor_z_100_400");
        noct = registerItem("nikkor_z_58_095_noct");
        supertele = registerItem("nikkor_z_600_tc");
        ultrawide = registerItem("nikkor_z_14_24");
        standardHd = registerHdItem("nikkor_z_24_120_hd");
        ultrawideHd = registerHdItem("nikkor_z_14_24_hd");
        longHd = registerHdItem("nikkor_z_100_400_hd");
        superteleHd = registerHdItem("nikkor_z_600_tc_hd");
        mediumBody = registerItem("hasselblad_x2d_ii");
        xcd = registerItem("hasselblad_xcd_35_100e");
        var fluoriteKey = ResourceKey.create(Registries.ITEM, id("fluorite_lens"));
        Registry.register(BuiltInRegistries.ITEM, fluoriteKey,
                new Item(new Item.Properties().setId(fluoriteKey)));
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
        menu = Registry.register(BuiltInRegistries.MENU,id("assembly"),new ExtendedMenuType<>(AssemblyMenu::new,ByteBufCodecs.VAR_INT));
        ResourceKey<CreativeModeTab> tab = ResourceKey.create(Registries.CREATIVE_MODE_TAB,id("equipment"));
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB,tab,FabricCreativeModeTab.builder()
                .title(Component.translatable("itemGroup.physical_camera.equipment"))
                .icon(() -> displayBody(true)).build());
        CreativeModeTabEvents.modifyOutputEvent(tab).register(output -> {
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
        });
        PayloadTypeRegistry.serverboundPlay().register(OpenAssembly.TYPE,StreamCodec.unit(OpenAssembly.INSTANCE));
        ServerPlayNetworking.registerGlobalReceiver(OpenAssembly.TYPE,(payload,context) -> openAssembly(context.player()));
        CameraPosePacket.register();
        CameraAlbumPacket.register();
    }

    static Identifier id(String path) { return Identifier.fromNamespaceAndPath("physical_camera",path); }

    private static Item registerItem(String path) {
        var key = ResourceKey.create(Registries.ITEM,id(path));
        return Registry.register(BuiltInRegistries.ITEM,key,new Item(new Item.Properties().setId(key).stacksTo(1)));
    }

    private static Item registerHdItem(String path) {
        var key = ResourceKey.create(Registries.ITEM,id(path));
        var lore = new ItemLore(List.of(Component.literal("(HD)").withStyle(ChatFormatting.GRAY)));
        return Registry.register(BuiltInRegistries.ITEM,key,new Item(new Item.Properties()
                .setId(key).stacksTo(1).component(DataComponents.LORE,lore)));
    }

    public static boolean hasHdLens(ItemStack bodyStack) {
        return isHdLens(fittedLens(bodyStack));
    }

    public static boolean isHdBody(ItemStack stack) { return stack.is(bodyHd); }

    public static boolean usesHdModel(ItemStack stack) {
        return isHdBody(stack) || isHdLens(stack) || hasHdLens(stack);
    }

    public static boolean usesImportedLens(ItemStack stack) {
        return isImportedLens(stack) || isImportedLens(fittedLens(stack));
    }

    private static boolean isImportedLens(ItemStack stack) {
        return stack.is(lens) || stack.is(ultrawide) || stack.is(longLens) || stack.is(supertele);
    }

    public static boolean isHdLens(ItemStack lensStack) {
        return lensStack.is(ultrawideHd) || lensStack.is(standardHd) || lensStack.is(longHd) || lensStack.is(superteleHd);
    }

    static ItemStack fittedLens(ItemStack bodyStack) {
        var contents = bodyStack.get(DataComponents.CONTAINER);
        if (contents == null) return ItemStack.EMPTY;
        var fitted = contents.copyOne();
        return canFit(bodyStack,fitted) ? fitted : ItemStack.EMPTY;
    }

    static boolean isBody(ItemStack stack) { return stack.is(body) || isHdBody(stack) || stack.is(mediumBody); }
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
        if (lensStack.isEmpty()) bodyStack.remove(DataComponents.CONTAINER);
        else bodyStack.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(lensStack)));
        var model = switch (lensType(lensStack)) {
            case Z24_120 -> lensStack.is(standardHd) ? STANDARD_HD_MODEL : MOUNTED_MODEL;
            case Z100_400 -> lensStack.is(longHd) ? LONG_HD_MODEL : LONG_MODEL;
            case Z58_NOCT -> NOCT_MODEL;
            case Z600_TC -> lensStack.is(superteleHd) ? SUPERTELE_HD_MODEL : SUPERTELE_MODEL;
            case Z14_24 -> lensStack.is(ultrawideHd) ? ULTRAWIDE_HD_MODEL : ULTRAWIDE_MODEL;
            case XCD35_100 -> XCD_MODEL;
            case null -> bodyStack.is(mediumBody) ? HASSEL_BODY_MODEL : BODY_MODEL;
        };
        bodyStack.set(DataComponents.ITEM_MODEL,isHdBody(bodyStack) ? withHdBody(model) : model);
    }

    static Identifier withHdBody(Identifier model) {
        return id(HD_BODY_MODEL.getPath()+model.getPath().substring(BODY_MODEL.getPath().length()));
    }

    static ItemStack displayBody(boolean attached) {
        var stack = new ItemStack(body);
        if (attached) stack.set(DataComponents.ITEM_MODEL,MOUNTED_MODEL);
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
        var model = stack.get(DataComponents.ITEM_MODEL);
        if (BODY_MODEL.equals(model)) return 0;
        if (MOUNTED_MODEL.equals(model)) return 24;
        if (EXTENDED_MODEL.equals(model)) return 120;
        return -1;
    }

    private static void openAssembly(ServerPlayer player) {
        var inventory = player.getInventory();
        int slot = canAssemble(inventory.getSelectedItem()) ? inventory.getSelectedSlot() : Inventory.SLOT_OFFHAND;
        var held = inventory.getItem(slot);
        if (!canAssemble(held) || player.isSpectator() || player.containerMenu != player.inventoryMenu) return;
        if (!isBody(held)) {
            var upgraded = held.transmuteCopy(body,1);
            fit(upgraded,legacyFocal(held) > 0 ? new ItemStack(lens) : ItemStack.EMPTY);
            inventory.setItem(slot,upgraded);
            if (held.getCount() > 1) {
                inventory.placeItemBackInInventory(held.copyWithCount(held.getCount()-1),Prediction.SERVER_ONLY);
            }
            player.inventoryMenu.broadcastChanges();
        }
        player.openMenu(new ExtendedMenuProvider<Integer>() {
            @Override public Integer getScreenOpeningData(ServerPlayer target) { return slot; }
            @Override public Component getDisplayName() { return Component.translatable("screen.physical_camera.assembly"); }
            @Override public AbstractContainerMenu createMenu(int id, Inventory inv, Player owner) {
                return new AssemblyMenu(id,inv,slot);
            }
        });
    }

    enum OpenAssembly implements CustomPacketPayload {
        INSTANCE;
        static final Type<OpenAssembly> TYPE = new Type<>(id("open_assembly_v2"));
        @Override public Type<OpenAssembly> type() { return TYPE; }
    }
}
