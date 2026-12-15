package dev.physicalcamera;

import java.util.List;
import net.minecraft.world.Container;
import net.minecraft.world.item.*;

record GlassCharge(String id, Item product, int amethyst, int gold, int lapis, int seconds) {
    int durationTicks() { return seconds*20; }

    static final int QUARTZ=32;
    static List<GlassCharge> recipes;

    static void register() {
        recipes=List.of(new GlassCharge("optical_glass",GlassMaterials.OPTICAL,0,0,0,30),
                new GlassCharge("ed_glass",GlassMaterials.ED,5,0,0,50),
                new GlassCharge("super_ed_glass",GlassMaterials.SUPER_ED,5,4,0,75),
                new GlassCharge("sr_glass",GlassMaterials.SR,5,1,10,80));
    }

    static boolean accepts(ItemStack stack) {
        return stack.is(GlassMaterials.QUARTZ) || stack.is(Items.AMETHYST_SHARD)
                || stack.is(Items.GOLD_INGOT) || stack.is(Items.LAPIS_LAZULI);
    }

    static GlassCharge match(Container inventory) {
        int quartz=0, amethyst=0, gold=0, lapis=0;
        for (int i=0;i<8;i++) {
            var s=inventory.getItem(i);
            if (s.isEmpty()) continue;
            if (s.is(GlassMaterials.QUARTZ)) quartz+=s.getCount();
            else if (s.is(Items.AMETHYST_SHARD)) amethyst+=s.getCount();
            else if (s.is(Items.GOLD_INGOT)) gold+=s.getCount();
            else if (s.is(Items.LAPIS_LAZULI)) lapis+=s.getCount();
            else return null;
        }
        if (quartz<QUARTZ) return null;
        for (var r:recipes) {
            if (enough(amethyst,r.amethyst) && enough(gold,r.gold) && enough(lapis,r.lapis)) return r;
        }
        return null;
    }

    private static boolean enough(int available,int cost) {
        return cost==0 ? available==0 : available>=cost;
    }

    void finish(Container inventory) {
        take(inventory,GlassMaterials.QUARTZ,QUARTZ);
        take(inventory,Items.AMETHYST_SHARD,amethyst);
        take(inventory,Items.GOLD_INGOT,gold);
        take(inventory,Items.LAPIS_LAZULI,lapis);
        var output=inventory.getItem(GlassFurnaceMenu.OUTPUT);
        if (output.isEmpty()) inventory.setItem(GlassFurnaceMenu.OUTPUT,new ItemStack(product));
        else { output.grow(1); inventory.setChanged(); }
    }

    private static void take(Container inventory,Item item,int needed) {
        for (int slot=0;slot<8 && needed>0;slot++) {
            if (inventory.getItem(slot).is(item)) needed-=inventory.removeItem(slot,needed).getCount();
        }
    }
}

