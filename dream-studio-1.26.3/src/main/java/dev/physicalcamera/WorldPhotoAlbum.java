package dev.physicalcamera;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/** Photos belonging to the save as a whole, shared across its dimensions and cameras. */
public final class WorldPhotoAlbum {
    private WorldPhotoAlbum() {}

    public static Path directory(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("dream_studio").resolve("photos");
    }

    /** JPEG files, ordered from oldest to newest. Call from an I/O worker. */
    public static List<Path> photos(MinecraftServer server) throws IOException {
        return photos(directory(server));
    }

    static List<Path> photos(Path directory) throws IOException {
        if (Files.notExists(directory)) return List.of();
        try (var files = Files.list(directory)) {
            return files.filter(path -> path.getFileName().toString().endsWith(".jpg"))
                    .filter(path -> Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))
                    .sorted().toList();
        }
    }

    static void save(Path directory, byte[] jpeg) throws IOException {
        AlbumPhoto.decode(jpeg);
        Files.createDirectories(directory);
        Path target = directory.resolve(System.currentTimeMillis()+"-"+UUID.randomUUID()+".jpg");
        Path temporary = Files.createTempFile(directory,"photo-",".tmp");
        try {
            Files.write(temporary,jpeg);
            try {
                Files.move(temporary,target,StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary,target);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    // Keep printed originals independently of whether the album entry is later deleted.
    static String preservePrint(MinecraftServer server, byte[] jpeg) throws IOException {
        String id = UUID.nameUUIDFromBytes(jpeg).toString();
        Path dir = directory(server).resolveSibling("prints");
        Files.createDirectories(dir);
        Path target = dir.resolve(id+".jpg");
        if (!Files.exists(target)) {
            Path temp = Files.createTempFile(dir,"print-",".tmp");
            try {
                Files.write(temp,jpeg);
                try { Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE); }
                catch (AtomicMoveNotSupportedException ignored) { Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING); }
            } finally { Files.deleteIfExists(temp); }
        }
        return id;
    }

    static byte[] read(Path photo) throws IOException {
        try (var stream = Files.newInputStream(photo)) {
            byte[] data = stream.readNBytes(AlbumPhoto.MAX_BYTES+1);
            if (data.length > AlbumPhoto.MAX_BYTES) throw new IOException("Album photo is too large");
            return data;
        }
    }
}
