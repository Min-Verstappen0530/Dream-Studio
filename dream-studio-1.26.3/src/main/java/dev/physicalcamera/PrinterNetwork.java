package dev.physicalcamera;

import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

final class PrinterNetwork {
    static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Command.TYPE,Command.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Page.TYPE,Page.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Print.TYPE,Print.CODEC);
        EntityTrackingEvents.START_TRACKING.register((entity,player)->{
            if (!(entity instanceof WallPhoto frame) || !ServerPlayNetworking.canSend(player,Print.TYPE)) return;
            String id = PrinterPhoto.printId(frame.contents());
            if (!id.matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")) return;
            var server = player.level().getServer();
            var path = WorldPhotoAlbum.directory(server).resolveSibling("prints").resolve(id+".jpg");
            net.minecraft.util.Util.ioPool().execute(()->{
                try {
                    var jpeg = WorldPhotoAlbum.read(path);
                    server.execute(()->{
                        if (PlayerLookup.tracking(frame).contains(player))
                            ServerPlayNetworking.send(player,new Print(frame.getId(),id,jpeg));
                    });
                } catch (java.io.IOException error) {
                    org.slf4j.LoggerFactory.getLogger("physical_camera").debug("Original print unavailable: {}",id);
                }
            });
        });
        ServerPlayNetworking.registerGlobalReceiver(Command.TYPE,(msg,ctx)->{
            if (ctx.player().containerMenu instanceof PrinterMenu menu && msg.menu()==menu.containerId)
                menu.command(msg.ticket(),msg.action());
        });
    }
    record Command(int menu,int ticket,int action) implements CustomPacketPayload {
        static final Type<Command> TYPE=new Type<>(CameraEquipment.id("printer_command"));
        static final StreamCodec<FriendlyByteBuf,Command> CODEC=StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Command::menu,ByteBufCodecs.VAR_INT,Command::ticket,ByteBufCodecs.VAR_INT,Command::action,Command::new);
        public Type<Command> type(){return TYPE;}
    }
    record Print(int entity,String id,byte[] jpeg) implements CustomPacketPayload {
        static final Type<Print> TYPE = new Type<>(CameraEquipment.id("framed_print"));
        static final StreamCodec<FriendlyByteBuf,Print> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Print::entity,ByteBufCodecs.STRING_UTF8,Print::id,
                ByteBufCodecs.byteArray(AlbumPhoto.MAX_BYTES),Print::jpeg,Print::new);
        public Type<Print> type() { return TYPE; }
    }
    record Page(int menu,int ticket,int index,int count,byte[] jpeg) implements CustomPacketPayload {
        static final Type<Page> TYPE=new Type<>(CameraEquipment.id("printer_page"));
        static final StreamCodec<FriendlyByteBuf,Page> CODEC=StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Page::menu,ByteBufCodecs.VAR_INT,Page::ticket,ByteBufCodecs.VAR_INT,Page::index,
                ByteBufCodecs.VAR_INT,Page::count,ByteBufCodecs.byteArray(PrinterPhoto.LIMIT),Page::jpeg,Page::new);
        public Type<Page> type(){return TYPE;}
    }
}
