package dev.physicalcamera;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Util;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class CameraAlbumPacket {
    private static final Logger LOGGER = LoggerFactory.getLogger("physical_camera");
    private static final byte[] EMPTY = new byte[0];
    static final int CHUNK_BYTES = 28 * 1024;

    private static final class Upload {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int nextPart;
    }

    private CameraAlbumPacket() {}

    static void register() {
        CameraPackets.registerClientbound(Page.TYPE);
        CameraPackets.registerClientbound(Saved.TYPE);
        Map<ServerPlayer,Upload> uploads = new WeakHashMap<>();
        CameraPackets.receive(Store.TYPE,(request,player) -> {
            if (request.part() == 0) uploads.put(player,new Upload());
            var upload = uploads.get(player);
            if (upload == null || upload.nextPart != request.part() || request.bytes().length == 0
                    || (!request.last() && request.bytes().length != CHUNK_BYTES)
                    || upload.bytes.size()+request.bytes().length > AlbumPhoto.MAX_BYTES) {
                uploads.remove(player);
                if (CameraPackets.canSend(player,Saved.TYPE)) CameraPackets.send(player,Saved.TYPE,new Saved(false));
                return;
            }
            upload.bytes.writeBytes(request.bytes());
            upload.nextPart++;
            if (!request.last()) return;
            uploads.remove(player);
            byte[] jpeg = upload.bytes.toByteArray();
            var server = player.level().getServer();
            var directory = WorldPhotoAlbum.directory(server);
            Util.ioPool().execute(() -> {
                boolean success = false;
                try {
                    WorldPhotoAlbum.save(directory,jpeg);
                    success = true;
                } catch (IOException | RuntimeException error) {
                    LOGGER.warn("Could not save the world album photo",error);
                }
                var reply = new Saved(success);
                server.execute(() -> {
                    if (CameraPackets.canSend(player,Saved.TYPE)) CameraPackets.send(player,Saved.TYPE,reply);
                });
            });
        });
        CameraPackets.receive(Request.TYPE,(request,player) -> {
            var server = player.level().getServer();
            var directory = WorldPhotoAlbum.directory(server);
            Util.ioPool().execute(() -> {
                Page reply;
                try {
                    var photos = WorldPhotoAlbum.photos(directory);
                    int count = photos.size();
                    int index = request.index() < 0 ? Math.max(0,count-1) : CameraMath.clamp(request.index(),0,Math.max(0,count-1));
                    byte[] jpeg = count == 0 ? EMPTY : WorldPhotoAlbum.read(photos.get(index));
                    reply = new Page(request.ticket(),index,count,jpeg);
                } catch (IOException | RuntimeException error) {
                    LOGGER.warn("Could not read the world album photo",error);
                    reply = new Page(request.ticket(),0,-1,EMPTY);
                }
                var page = reply;
                server.execute(() -> {
                    if (CameraPackets.canSend(player,Page.TYPE)) CameraPackets.send(player,Page.TYPE,page);
                });
            });
        });
    }

    record Store(int part, boolean last, byte[] bytes) {
        static final CameraPacket<Store> TYPE = new CameraPacket<>(CameraEquipment.id("album_store"),
                buffer -> new Store(buffer.readVarInt(), buffer.readBoolean(), buffer.readByteArray(CHUNK_BYTES)),
                (buffer, value) -> {
                    buffer.writeVarInt(value.part());
                    buffer.writeBoolean(value.last());
                    buffer.writeByteArray(value.bytes());
                });
    }

    record Request(int ticket, int index) {
        static final CameraPacket<Request> TYPE = new CameraPacket<>(CameraEquipment.id("album_request"),
                buffer -> new Request(buffer.readVarInt(), buffer.readVarInt()),
                (buffer, value) -> {
                    buffer.writeVarInt(value.ticket());
                    buffer.writeVarInt(value.index());
                });
    }

    record Page(int ticket, int index, int count, byte[] jpeg) {
        static final CameraPacket<Page> TYPE = new CameraPacket<>(CameraEquipment.id("album_page"),
                buffer -> new Page(buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(), buffer.readByteArray(AlbumPhoto.MAX_BYTES)),
                (buffer, value) -> {
                    buffer.writeVarInt(value.ticket());
                    buffer.writeVarInt(value.index());
                    buffer.writeVarInt(value.count());
                    buffer.writeByteArray(value.jpeg());
                });
    }

    record Saved(boolean success) {
        static final CameraPacket<Saved> TYPE = new CameraPacket<>(CameraEquipment.id("album_saved"),
                buffer -> new Saved(buffer.readBoolean()),
                (buffer, value) -> {
                    buffer.writeBoolean(value.success());
                });
    }
}
