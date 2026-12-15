package dev.physicalcamera;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Util;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class CameraAlbumPacket {
    private static final Logger LOGGER = LoggerFactory.getLogger("physical_camera");
    private static final byte[] EMPTY = new byte[0];
    static final int CHUNK_BYTES = 28 * 1024;

    private record Selection(int ticket, int index, Path file) {}

    private static final class Upload {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int nextPart;
    }

    private CameraAlbumPacket() {}

    static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Store.TYPE,Store.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE,Request.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Delete.TYPE,Delete.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Page.TYPE,Page.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Saved.TYPE,Saved.CODEC);
        Map<ServerPlayer,Upload> uploads = new WeakHashMap<>();
        Map<ServerPlayer,Selection> selections = new WeakHashMap<>();
        ServerPlayNetworking.registerGlobalReceiver(Store.TYPE,(request,context) -> {
            var player = context.player();
            if (request.part() == 0) uploads.put(player,new Upload());
            var upload = uploads.get(player);
            if (upload == null || upload.nextPart != request.part() || request.bytes().length == 0
                    || (!request.last() && request.bytes().length != CHUNK_BYTES)
                    || upload.bytes.size()+request.bytes().length > AlbumPhoto.MAX_BYTES) {
                uploads.remove(player);
                if (ServerPlayNetworking.canSend(player,Saved.TYPE)) ServerPlayNetworking.send(player,new Saved(false));
                return;
            }
            upload.bytes.writeBytes(request.bytes());
            upload.nextPart++;
            if (!request.last()) return;
            uploads.remove(player);
            byte[] jpeg = upload.bytes.toByteArray();
            var server = context.server();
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
                    if (ServerPlayNetworking.canSend(player,Saved.TYPE)) ServerPlayNetworking.send(player,reply);
                });
            });
        });
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE,(request,context) -> {
            loadPage(context.server(),context.player(),selections,request,null);
        });
        ServerPlayNetworking.registerGlobalReceiver(Delete.TYPE,(request,context) -> {
            var player = context.player();
            var shown = selections.get(player);
            boolean allowed = shown != null && shown.ticket() == request.shownTicket()
                    && (CameraEquipment.isHdBody(player.getMainHandItem()) || CameraEquipment.isHdBody(player.getOffhandItem()));
            loadPage(context.server(),player,selections,new Request(request.ticket(),shown == null ? -1 : shown.index()),
                    allowed ? shown.file() : null);
        });
    }

    private static void loadPage(net.minecraft.server.MinecraftServer server, ServerPlayer player,
                                 Map<ServerPlayer,Selection> selections, Request request, Path delete) {
        var pending = new Selection(request.ticket(),request.index(),null);
        selections.put(player,pending);
        var directory = WorldPhotoAlbum.directory(server);
        Util.ioPool().execute(() -> {
            Path file = null;
            Page result;
            try {
                // The target comes exclusively from the last page served to this player.
                if (delete != null) Files.deleteIfExists(delete);
                var photos = WorldPhotoAlbum.photos(directory);
                int last = Math.max(0,photos.size()-1);
                int index = request.index() < 0 ? last : Math.clamp(request.index(),0,last);
                file = photos.isEmpty() ? null : photos.get(index);
                result = new Page(request.ticket(),index,photos.size(),file == null ? EMPTY : WorldPhotoAlbum.read(file));
            } catch (IOException | RuntimeException error) {
                LOGGER.warn("Could not update the world album view",error);
                file = null;
                result = new Page(request.ticket(),0,-1,EMPTY);
            }
            var selected = new Selection(request.ticket(),result.index(),file);
            var reply = result;
            server.execute(() -> {
                if (selections.get(player) != pending || !ServerPlayNetworking.canSend(player,Page.TYPE)) return;
                selections.put(player,selected);
                ServerPlayNetworking.send(player,reply);
            });
        });
    }

    record Store(int part, boolean last, byte[] bytes) implements CustomPacketPayload {
        static final Type<Store> TYPE = new Type<>(CameraEquipment.id("album_store"));
        static final StreamCodec<FriendlyByteBuf,Store> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Store::part,ByteBufCodecs.BOOL,Store::last,
                ByteBufCodecs.byteArray(CHUNK_BYTES),Store::bytes,Store::new);
        @Override public Type<Store> type() { return TYPE; }
    }

    record Request(int ticket, int index) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(CameraEquipment.id("album_request"));
        static final StreamCodec<FriendlyByteBuf,Request> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Request::ticket,ByteBufCodecs.VAR_INT,Request::index,Request::new);
        @Override public Type<Request> type() { return TYPE; }
    }

    record Delete(int shownTicket, int ticket) implements CustomPacketPayload {
        static final Type<Delete> TYPE = new Type<>(CameraEquipment.id("album_delete"));
        static final StreamCodec<FriendlyByteBuf,Delete> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Delete::shownTicket,ByteBufCodecs.VAR_INT,Delete::ticket,Delete::new);
        @Override public Type<Delete> type() { return TYPE; }
    }

    record Page(int ticket, int index, int count, byte[] jpeg) implements CustomPacketPayload {
        static final Type<Page> TYPE = new Type<>(CameraEquipment.id("album_page"));
        static final StreamCodec<FriendlyByteBuf,Page> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Page::ticket,ByteBufCodecs.VAR_INT,Page::index,ByteBufCodecs.VAR_INT,Page::count,
                ByteBufCodecs.byteArray(AlbumPhoto.MAX_BYTES),Page::jpeg,Page::new);
        @Override public Type<Page> type() { return TYPE; }
    }

    record Saved(boolean success) implements CustomPacketPayload {
        static final Type<Saved> TYPE = new Type<>(CameraEquipment.id("album_saved"));
        static final StreamCodec<FriendlyByteBuf,Saved> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL,Saved::success,Saved::new);
        @Override public Type<Saved> type() { return TYPE; }
    }
}
