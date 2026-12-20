package dev.hyperslice.world;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * On-disk persistence of modified 4D chunks. Layout: {@code <root>/r.<rx>.<rz>.<rw>/c.<cx>.<cy>.<cz>.<cw>.hc}
 * where r* = c* >> 3, so a directory holds at most 8x8x8 columns of vertical sections. Unmodified chunks are never
 * written - they regenerate from the seed.
 *
 * File: gzip(magic "HC4D", version, palette of block *names*, uniform flag or 65536 palette indices).
 * Because palettes store names, saves survive registry changes (unknown names become air).
 */
public final class ChunkIO {
    private static final int MAGIC = 0x48433444; // "HC4D"
    private static final int VERSION = 1;
    private final Path root;

    public ChunkIO(Path root) {
        this.root = root;
    }

    public Path root() { return root; }

    private Path file(int cx, int cy, int cz, int cw) {
        String dir = "r." + (cx >> 3) + "." + (cz >> 3) + "." + (cw >> 3);
        return root.resolve(dir).resolve("c." + cx + "." + cy + "." + cz + "." + cw + ".hc");
    }

    public boolean exists(int cx, int cy, int cz, int cw) { return Files.exists(file(cx, cy, cz, cw)); }

    public synchronized void save(HyperChunk c) {
        Path f = file(c.cx, c.cy, c.cz, c.cw);
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                new GZIPOutputStream(Files.newOutputStream(tmp))))) {
                write(c, out);
            }
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to save 4D chunk " + f, e);
        }
    }

    /** @return true if a file existed and was loaded into the chunk */
    public boolean load(HyperChunk c) {
        Path f = file(c.cx, c.cy, c.cz, c.cw);
        if (!Files.exists(f)) return false;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
            new GZIPInputStream(Files.newInputStream(f))))) {
            read(c, in);
            return true;
        } catch (IOException e) {
            System.err.println("[hyperslice] corrupt 4D chunk file " + f + ": " + e);
            return false;
        }
    }

    public Set<Long> listKeys() {
        Set<Long> keys = new HashSet<>();
        if (!Files.isDirectory(root)) return keys;
        try (Stream<Path> dirs = Files.list(root)) {
            for (Path d : (Iterable<Path>) dirs::iterator) {
                if (!Files.isDirectory(d)) continue;
                try (Stream<Path> files = Files.list(d)) {
                    for (Path p : (Iterable<Path>) files::iterator) {
                        String n = p.getFileName().toString();
                        if (!n.startsWith("c.") || !n.endsWith(".hc")) continue;
                        String[] s = n.substring(2, n.length() - 3).split("\\.");
                        if (s.length != 4) continue;
                        keys.add(HyperWorld.key(Integer.parseInt(s[0]), Integer.parseInt(s[1]),
                            Integer.parseInt(s[2]), Integer.parseInt(s[3])));
                    }
                }
            }
        } catch (IOException | NumberFormatException e) {
            System.err.println("[hyperslice] failed listing chunk files: " + e);
        }
        return keys;
    }

    // ------------------------------------------------------------------ (de)serialisation, also used for tests

    public static void write(HyperChunk c, DataOutputStream out) throws IOException {
        short[] data = c.copyBlocks();
        Map<Short, Integer> palette = new LinkedHashMap<>();
        for (short s : data) palette.putIfAbsent(s, palette.size());
        out.writeInt(MAGIC);
        out.writeByte(VERSION);
        out.writeShort(palette.size());
        for (short id : palette.keySet()) out.writeUTF(HyperBlocks.nameOf(id));
        if (palette.size() == 1) {
            out.writeByte(0);
            return;
        }
        boolean bytes = palette.size() <= 256;
        out.writeByte(bytes ? 1 : 2);
        for (short s : data) {
            int i = palette.get(s);
            if (bytes) out.writeByte(i); else out.writeShort(i);
        }
    }

    public static void read(HyperChunk c, DataInputStream in) throws IOException {
        if (in.readInt() != MAGIC) throw new IOException("bad magic");
        int version = in.readUnsignedByte();
        if (version != VERSION) throw new IOException("unsupported version " + version);
        int n = in.readUnsignedShort();
        short[] ids = new short[n];
        for (int i = 0; i < n; i++) {
            short id = HyperBlocks.idOf(in.readUTF());
            ids[i] = id < 0 ? HyperBlocks.AIR : id;
        }
        int mode = in.readUnsignedByte();
        if (mode == 0) {
            c.setUniform(ids[0]);
            return;
        }
        short[] data = new short[HyperChunk.VOLUME];
        for (int i = 0; i < data.length; i++) data[i] = ids[mode == 1 ? in.readUnsignedByte() : in.readUnsignedShort()];
        c.fill(data);
    }
}
