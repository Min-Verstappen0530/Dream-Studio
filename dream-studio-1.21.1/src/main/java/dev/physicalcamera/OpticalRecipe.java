package dev.physicalcamera;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

record OpticalRecipe(Item lens,String shortName,int seconds,List<Material> materials) {
    record Material(Item item,int count) {
        ItemStack icon() { return new ItemStack(item,count); }
    }
    static List<OpticalRecipe> all;

    // Diameter and retracted length from the lens mount flange, in millimetres.
    // Each unclassified element consumes one standard optical element.
    private record Design(double diameter,double length,int seconds,List<Material> glass) {
        Design(double diameter,double length,int seconds,Material... glass) { this(diameter,length,seconds,List.of(glass)); }

        OpticalRecipe variant(Item lens,String name) {
            var ingredients=new ArrayList<>(glass);
            int electronic=(int)Math.ceil((diameter+length)/80.0);
            int structural=(int)Math.ceil(diameter*length/2500.0);
            ingredients.add(new Material(OpticalMaterials.ELECTRONIC,electronic));
            ingredients.add(new Material(OpticalMaterials.STRUCTURAL,structural));
            return new OpticalRecipe(lens,name,seconds,List.copyOf(ingredients));
        }
    }
    static void register(List<Item> glass) {
        var regular=glass.get(0);
        var ed=glass.get(1);
        var superEd=glass.get(2);
        var aspherical=glass.get(3);
        var asphericalEd=glass.get(4);
        var fluorite=glass.get(6);
        var sr=glass.get(7);
        var bareRegular=OpticalMaterials.REGULAR;
        var bareEd=OpticalMaterials.ED;
        var bareAspherical=OpticalMaterials.ASPHERICAL;
        // Glass totals follow manufacturer diagrams. Coating splits are gameplay values.
        var standard=new Design(84,118,18,new Material(bareRegular,8),new Material(regular,1),
                new Material(ed,3),new Material(bareAspherical,3),new Material(asphericalEd,1));
        var wide=new Design(88.5,124.5,24,new Material(bareRegular,6),new Material(regular,3),
                new Material(bareEd,3),new Material(ed,1),new Material(aspherical,3));
        var noct=new Design(102,153,38,new Material(regular,10),new Material(ed,4),new Material(aspherical,3));
        var tele=new Design(98,222,32,new Material(bareRegular,13),new Material(regular,4),
                new Material(bareEd,2),new Material(ed,4),new Material(superEd,2));
        // The 26 elements already include the seven elements in the built-in teleconverter.
        var tc=new Design(165,437,55,new Material(regular,18),
                new Material(ed,3),new Material(superEd,1),new Material(fluorite,2),new Material(sr,2));
        // One XCD element has both ED hatching and aspherical colouring on the official diagram.
        var xcd=new Design(90,133,35,new Material(bareRegular,3),new Material(regular,6),
                new Material(ed,4),new Material(bareAspherical,1),new Material(aspherical,1),new Material(asphericalEd,1));
        all=List.of(
            standard.variant(CameraEquipment.lens,"24–120 / 4 S"),
            wide.variant(CameraEquipment.ultrawide,"14–24 / 2.8 S"),
            noct.variant(CameraEquipment.noct,"58 / 0.95 Noct"),
            tele.variant(CameraEquipment.longLens,"100–400 VR S"),
            tc.variant(CameraEquipment.supertele,"600 / 4 TC VR S"),
            xcd.variant(CameraEquipment.xcd,"XCD 35–100E"),
            standard.variant(CameraEquipment.standardHd,"24–120 / 4 S HD"),
            wide.variant(CameraEquipment.ultrawideHd,"14–24 / 2.8 HD"),
            tele.variant(CameraEquipment.longHd,"100–400 VR HD"),
            tc.variant(CameraEquipment.superteleHd,"600 / 4 TC HD"));
    }

    boolean supplied(Container inventory) {
        for (var need:materials) {
            int count=0;
            for (int slot=0;slot<OpticalWorkbenchMenu.INPUTS;slot++) {
                var stack=inventory.getItem(slot);
                if (stack.is(need.item())) count+=stack.getCount();
            }
            if (count<need.count()) return false;
        }
        return true;
    }
}

