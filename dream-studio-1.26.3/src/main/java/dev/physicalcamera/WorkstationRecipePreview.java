package dev.physicalcamera;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

final class WorkstationRecipePreview {
    private static final int INK = 0xff242424, MUTED = 0xff404040, PANEL = 0xffb4b4b4;
    private static final Identifier CRAFTING = Identifier.fromNamespaceAndPath("minecraft","textures/gui/container/crafting_table.png");
    private static final Identifier CASTING = CameraEquipment.id("textures/gui/container/casting_cycle.png");
    private WorkstationRecipePreview() {}

    static void draw(GuiGraphicsExtractor g, WorkstationRecipe recipe, int x, int y) {
        var station = recipe.station();
        var font = Minecraft.getInstance().font;
        switch (station) {
            case CNC, OPTICAL -> machine(g,recipe,x,y);
            case ELECTRONICS, CAMERA -> blit(g,CRAFTING,x,y,station.width,station.height,256,256);
            default -> {
                blit(g,CameraEquipment.id("textures/gui/container/"+station.texture+".png"),x,y,station.width,station.height,256,256);
                if (station == WorkstationRecipe.Station.CASTING) blit(g,CASTING,x+75,y+30,76,56,608,224);
                if (station == WorkstationRecipe.Station.COATING) {
                    // The coated lens replaces the input lens in its socket.
                    var spot = station.output;
                    well(g,x+spot.x(),y+spot.y());
                    var output = tr("glass_furnace.output");
                    label(g,output,x+spot.x()+8-font.width(output)/2,y+92,MUTED);
                }
                if (station == WorkstationRecipe.Station.GLASS) GlassFurnaceScreen.drawProcessLabels(g,font,x,y);
                if (station == WorkstationRecipe.Station.PRINTING) {
                    var hint = Component.translatable("screen.physical_camera.recipe.select_photo");
                    label(g,hint,x+(station.width-font.width(hint))/2,y+56,MUTED);
                }
            }
        }
        label(g,new ItemStack(station.item).getHoverName(),x+(station.width==304?14:8),y+5,INK);
        if (station.width != 304) rect(g,x+1,y+station.height-2,station.width-2,1,0xff555555);
    }

    private static void machine(GuiGraphicsExtractor g, WorkstationRecipe recipe, int x, int y) {
        var station = recipe.station();
        boolean optical = station == WorkstationRecipe.Station.OPTICAL;
        var font = Minecraft.getInstance().font;
        rect(g,x,y,station.width,station.height,0xff000000);
        rect(g,x+1,y+1,station.width-2,station.height-2,0xff555555);
        rect(g,x+2,y+2,station.width-4,station.height-4,0xffc6c6c6);
        rect(g,x+2,y+2,station.width-5,2,0xffffffff);
        rect(g,x+2,y+2,2,station.height-5,0xffffffff);
        rect(g,x+6,y+19,107,112,PANEL);
        rect(g,x+116,y+19,optical?182:131,112,PANEL);
        if (optical) {
            label(g,tr("optical_workbench.catalog"),x+10,y+21,MUTED);
            int selected = 0;
            for (int i=0; i<OpticalRecipe.all.size(); i++) {
                if (recipe.result().is(OpticalRecipe.all.get(i).lens())) {
                    selected = i;
                    break;
                }
            }
            var spec = OpticalRecipe.all.get(selected);
            int first = Math.min(selected,OpticalRecipe.all.size()-5);
            for (int i=0; i<5; i++) {
                var option = OpticalRecipe.all.get(first+i);
                row(g,x,y+32+19*i,new ItemStack(option.lens()),option.shortName(),first+i==selected);
            }
            rect(g,x+108,y+32,3,95,0xff8b8b8b);
            rect(g,x+107,y+32+first*60/(OpticalRecipe.all.size()-5),4,35,0xffeeeeee);
            label(g,Component.literal(spec.shortName()),x+122,y+23,INK);
            label(g,tr("optical_workbench.materials"),x+122,y+34,MUTED);
            var inputTitle = tr("optical_workbench.input");
            label(g,inputTitle,x+OpticalWorkbenchMenu.INPUT_X+35-font.width(inputTitle)/2,y+34,MUTED);
            for (int i=0; i<recipe.parts().size(); i++) {
                var part = recipe.parts().get(i);
                int px=x+122+32*(i%3), py=y+45+18*(i/3);
                item(g,part,px,py);
                label(g,Component.literal(Integer.toString(part.getCount())),px+16,py+6,MUTED);
            }
            for (int i=0; i<OpticalWorkbenchMenu.INPUTS; i++) {
                var spot=station.input(i,0);
                well(g,x+spot.x(),y+spot.y());
            }
            rect(g,x+121,y+100,172,1,0xff808080);
            label(g,tr("glass_furnace.output"),x+123,y+106,INK);
            label(g,tr("optical_workbench.seconds",spec.seconds()),x+123,y+119,MUTED);
        } else {
            label(g,tr("cnc.operations"),x+10,y+21,MUTED);
            int product=0;
            for (int i=0;i<CncJob.PRODUCT_COUNT;i++) {
                var option=CncJob.result(i);
                boolean chosen=recipe.result().is(option.getItem());
                if (chosen) product=i;
                row(g,x,y+32+19*i,option,option.getHoverName().getString(),chosen);
            }
            label(g,Component.literal(font.plainSubstrByWidth(recipe.result().getHoverName().getString(),119)),x+122,y+23,INK);
            rect(g,x+121,y+36,120,1,0xff909090);
            var count = Component.literal(Integer.toString(CncJob.cost(product)));
            int materialX = x+147-(17+font.width(count))/2;
            item(g,recipe.parts().get(0),materialX,y+39);
            label(g,count,materialX+17,y+44,MUTED);
            var output=tr("cnc.output");
            label(g,output,x+223-font.width(output)/2,y+44,MUTED);
            rect(g,x+251,y+48,47,44,0xff737373);
            rect(g,x+252,y+49,45,42,PANEL);
            well(g,x+139,y+59);
            well(g,x+264,y+61);
            rect(g,x+284,y+59,4,18,MUTED);
            rect(g,x+122,y+87,120,6,MUTED);
            rect(g,x+123,y+88,118,4,0xff8b8b8b);
            rect(g,x+121,y+100,120,1,0xff808080);
            label(g,tr("cnc.yield",recipe.result().getCount()),x+123,y+105,INK);
            label(g,tr("cnc.duration",(CncJob.duration(product)+19)/20),x+123,y+117,MUTED);
            rect(g,x+177,y+104,64,20,0xff444444);
            var start=tr("cnc.start");
            label(g,start,x+209-font.width(start)/2,y+110,0xffeeeeee);
        }
        var spot = station.output;
        rect(g,x+spot.x()-3,y+spot.y()-3,22,22,MUTED);
        well(g,x+spot.x(),y+spot.y());
    }

    private static void row(GuiGraphicsExtractor g,int x,int y,ItemStack stack,String name,boolean selected) {
        rect(g,x+8,y,98,18,selected?0xffe5e5e5:0xffa8a8a8);
        if (selected) rect(g,x+8,y,2,18,0xff555555);
        item(g,stack,x+11,y+1);
        var text=Minecraft.getInstance().font.plainSubstrByWidth(name,75);
        label(g,Component.literal(text),x+29,y+5,selected?INK:MUTED);
    }

    private static Component tr(String suffix,Object... args) {
        return Component.translatable("screen.physical_camera."+suffix,args);
    }

    private static void well(GuiGraphicsExtractor g,int x,int y) {
        rect(g,x-1,y-1,18,18,0xffffffff);
        rect(g,x-1,y-1,17,17,0xff373737);
        rect(g,x,y,16,16,0xff8b8b8b);
    }

    private static void rect(GuiGraphicsExtractor g,int x,int y,int width,int height,int color) {
        g.fill(x,y,x+width,y+height,color);
    }

    private static void label(GuiGraphicsExtractor g,Component text,int x,int y,int color) {
        g.text(Minecraft.getInstance().font,text,x,y,color,false);
    }

    private static void item(GuiGraphicsExtractor g,ItemStack stack,int x,int y) { g.fakeItem(stack,x,y); }

    private static void blit(GuiGraphicsExtractor g, Identifier texture,int x,int y,int w,int h,int textureWidth,int textureHeight) {
        g.blit(RenderPipelines.GUI_TEXTURED,texture,x,y,0,0,w,h,textureWidth,textureHeight);
    }
}
