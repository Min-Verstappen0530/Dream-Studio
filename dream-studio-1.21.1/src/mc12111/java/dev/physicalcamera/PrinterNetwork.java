package dev.physicalcamera;

import net.fabricmc.fabric.api.networking.v1.*;

final class PrinterNetwork {
    static void register() {
        CameraPackets.registerClientbound(Page.TYPE);
        CameraPackets.registerClientbound(Print.TYPE);
        EntityTrackingEvents.START_TRACKING.register((entity,player)->{
            if (!(entity instanceof WallPhoto frame) || !CameraPackets.canSend(player,Print.TYPE)) return;
            String id = PrinterPhoto.printId(frame.contents());
            if (!id.matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")) return;
            var server = player.level().getServer();
            var path = WorldPhotoAlbum.directory(server).resolveSibling("prints").resolve(id+".jpg");
            net.minecraft.util.Util.ioPool().execute(()->{
                try {
                    var jpeg = WorldPhotoAlbum.read(path);
                    server.execute(()->{
                        if (PlayerLookup.tracking(frame).contains(player))
                            CameraPackets.send(player,Print.TYPE,new Print(frame.getId(),id,jpeg));
                    });
                } catch (java.io.IOException error) {
                    org.slf4j.LoggerFactory.getLogger("physical_camera").debug("Original print unavailable: {}",id);
                }
            });
        });
        CameraPackets.receive(Command.TYPE,(msg,player)->{
            if (player.containerMenu instanceof PrinterMenu menu && msg.menu()==menu.containerId)
                menu.command(msg.ticket(),msg.action());
        });
    }
    record Command(int menu,int ticket,int action) {
        static final CameraPacket<Command> TYPE = new CameraPacket<>(CameraEquipment.id("printer_command"),
                buffer -> new Command(buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt()),
                (buffer, value) -> {
                    buffer.writeVarInt(value.menu());
                    buffer.writeVarInt(value.ticket());
                    buffer.writeVarInt(value.action());
                });
    }
    record Print(int entity,String id,byte[] jpeg) {
        static final CameraPacket<Print> TYPE = new CameraPacket<>(CameraEquipment.id("framed_print"),
                buffer -> new Print(buffer.readVarInt(), buffer.readUtf(), buffer.readByteArray(AlbumPhoto.MAX_BYTES)),
                (buffer, value) -> {
                    buffer.writeVarInt(value.entity());
                    buffer.writeUtf(value.id());
                    buffer.writeByteArray(value.jpeg());
                });
    }
    record Page(int menu,int ticket,int index,int count,byte[] jpeg) {
        static final CameraPacket<Page> TYPE = new CameraPacket<>(CameraEquipment.id("printer_page"),
                buffer -> new Page(buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(), buffer.readByteArray(PrinterPhoto.LIMIT)),
                (buffer, value) -> {
                    buffer.writeVarInt(value.menu());
                    buffer.writeVarInt(value.ticket());
                    buffer.writeVarInt(value.index());
                    buffer.writeVarInt(value.count());
                    buffer.writeByteArray(value.jpeg());
                });
    }
}
