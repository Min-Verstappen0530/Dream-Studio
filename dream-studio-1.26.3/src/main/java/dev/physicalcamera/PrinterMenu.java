package dev.physicalcamera;

import java.nio.file.*;
import java.util.Collections;
import net.minecraft.core.BlockPos;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.server.level.ServerPlayer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

public final class PrinterMenu extends AbstractContainerMenu {
    static final int CAMERA=0, PAPER=1, PIGMENT=2, OUTPUT=3, SLOTS=4, WIDTH=224, HEIGHT=232;
    static final int PREVIOUS=1, NEXT=2, ARM=3, CANCEL=4, DELETE=5, PRINT=6;
    final Container inventory;
    private final ServerPlayer owner;
    private static final byte[] EMPTY = new byte[0];
    private boolean connected, loading, armed;
    private int ticket, index, count;
    private Path selection;
    private byte[] photo = EMPTY, original = EMPTY;
    public PrinterMenu(int id,Inventory bag,BlockPos pos) { this(id,bag,new SimpleContainer(SLOTS)); }
    PrinterMenu(int id,Inventory bag,Container inventory) {
        super(PrinterBlock.MENU,id);
        this.inventory=inventory;
        owner=bag.player instanceof ServerPlayer player ? player : null;
        int[] x={25,57,89,181};
        for (int i=0;i<SLOTS;i++) {
            final int role=i;
            addSlot(new Slot(inventory,i,x[i],127) {
                @Override public boolean mayPlace(ItemStack stack) {
                    return switch(role) {
                        case CAMERA -> CameraEquipment.canAssemble(stack);
                        case PAPER -> stack.is(PrinterBlock.paper);
                        case PIGMENT -> stack.is(PrinterBlock.pigment);
                        default -> false;
                    };
                }
                @Override public int getMaxStackSize() { return role==CAMERA || role==OUTPUT ? 1 : 64; }
            });
        }
        for (int i=0;i<27;i++) addSlot(new Slot(bag,9+i,32+i%9*18,151+i/9*18));
        for (int i=0;i<9;i++) addSlot(new Slot(bag,i,32+i*18,211));
    }
    boolean hasCamera() { return CameraEquipment.canAssemble(inventory.getItem(CAMERA)); }
    boolean stocked() { return inventory.getItem(PAPER).is(PrinterBlock.paper)
            && inventory.getItem(PIGMENT).is(PrinterBlock.pigment) && inventory.getItem(OUTPUT).isEmpty(); }

    @Override public void broadcastChanges() {
        super.broadcastChanges();
        if (owner==null || owner.containerMenu!=this || hasCamera()==connected) return;
        connected=hasCamera();
        if (connected) load(0);
        else {
            ticket++; armed=false; loading=false; selection=null; photo=original=EMPTY; count=0; index=0;
            send();
        }
    }
    private void send() {
        ServerPlayNetworking.send(owner,new PrinterNetwork.Page(containerId,ticket,index,count,photo));
    }
    private void load(int step) {
        var server=owner.level().getServer();
        var directory=WorldPhotoAlbum.directory(server);
        var previous=selection;
        int fallback=index;
        int request=++ticket;
        loading=true;
        armed=false;
        java.util.concurrent.CompletableFuture.supplyAsync(()->{
            try {
                var files=WorldPhotoAlbum.photos(directory);
                if (files.isEmpty()) return new Selection(null,0,0,EMPTY,EMPTY);
                int base=previous==null ? files.size()-1 : Collections.binarySearch(files,previous);
                int next=base<0 ? Math.min(-base-1,files.size()-1) : Math.floorMod(base+step,files.size());
                var file=files.get(next);
                try {
                    var jpeg = WorldPhotoAlbum.read(file);
                    return new Selection(file,next,files.size(),PrinterPhoto.forPaper(jpeg),jpeg);
                } catch (java.io.IOException invalid) {
                    org.slf4j.LoggerFactory.getLogger("physical_camera").warn("Cannot display album photo {}",file.getFileName(),invalid);
                    return new Selection(file,next,files.size(),EMPTY,EMPTY);
                }
            } catch (Exception e) {
                org.slf4j.LoggerFactory.getLogger("physical_camera").warn("Could not load printer album",e);
                return new Selection(null,fallback,-1,EMPTY,EMPTY);
            }
        },net.minecraft.util.Util.ioPool()).thenAccept(result->server.execute(()->{
            if (owner.containerMenu!=this || request!=ticket || !stillValid(owner) || !hasCamera()) return;
            selection=result.file(); index=result.index(); count=result.count(); photo=result.jpeg(); original=result.original(); loading=false; send();
        }));
    }
    private record Selection(Path file,int index,int count,byte[] jpeg,byte[] original) {}
    void command(int serial,int action) {
        if (owner==null || owner.containerMenu!=this || owner.isSpectator() || !stillValid(owner)
                || !hasCamera() || loading || serial!=ticket) return;
        if (action==PREVIOUS || action==NEXT) { load(action==NEXT ? 1 : -1); return; }
        if (selection==null) return;
        if (action==ARM || action==CANCEL) { armed=action==ARM; return; }
        if (!Files.isRegularFile(selection,LinkOption.NOFOLLOW_LINKS)) { load(0); return; }
        if (action==PRINT && !armed && photo.length>0 && stocked()) {
            ItemStack result;
            try {
                var printId = WorldPhotoAlbum.preservePrint(owner.level().getServer(),original);
                result = PrinterPhoto.item(photo,printId);
            } catch (java.io.IOException error) {
                org.slf4j.LoggerFactory.getLogger("physical_camera").warn("Could not save full-resolution print",error);
                return;
            }
            inventory.removeItem(PAPER,1);
            inventory.removeItem(PIGMENT,1);
            inventory.setItem(OUTPUT,result);
            inventory.setChanged();
            broadcastChanges();
        } else if (action==DELETE && armed) {
            armed=false;
            try { Files.deleteIfExists(selection); }
            catch (java.io.IOException e) { org.slf4j.LoggerFactory.getLogger("physical_camera").warn("Could not delete selected photo",e); }
            load(0);
        }
    }
    @Override public boolean stillValid(Player player) { return inventory.stillValid(player); }
    @Override public ItemStack quickMoveStack(Player player,int index) {
        if (index<0 || index>=slots.size()) return ItemStack.EMPTY;
        Slot slot=getSlot(index);
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack stack=slot.getItem(), before=stack.copy();
        boolean moved;
        if (index<SLOTS) moved=moveItemStackTo(stack,SLOTS,slots.size(),true);
        else if (getSlot(CAMERA).mayPlace(stack)) moved=moveItemStackTo(stack,CAMERA,CAMERA+1,false);
        else if (getSlot(PAPER).mayPlace(stack)) moved=moveItemStackTo(stack,PAPER,PAPER+1,false);
        else if (getSlot(PIGMENT).mayPlace(stack)) moved=moveItemStackTo(stack,PIGMENT,PIGMENT+1,false);
        else moved=index<SLOTS+27 ? moveItemStackTo(stack,SLOTS+27,slots.size(),false)
                                  : moveItemStackTo(stack,SLOTS,SLOTS+27,false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY); else slot.setChanged();
        slot.onTake(player,stack);
        return before;
    }
}
