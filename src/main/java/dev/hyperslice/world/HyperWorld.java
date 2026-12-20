package dev.hyperslice.world;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The authoritative (server) or mirrored (client) 4D voxel world.
 *
 * <ul>
 *   <li>Infinite in X, Z and W; vertical extent is {@link #HEIGHT} blocks (8 sections of 16).</li>
 *   <li>Chunks are generated lazily and deterministically from the seed; only chunks that differ from the generated
 *       baseline are ever persisted or sent over the network (as sparse diffs).</li>
 *   <li>Thread-safe for concurrent readers (mesh workers) and a writer (game thread).</li>
 * </ul>
 */
public final class HyperWorld {
    public static final int SECTIONS_Y = 8;
    public static final int HEIGHT = SECTIONS_Y * HyperChunk.SIZE;

    @FunctionalInterface
    public interface ChangeListener {
        void onBlockChanged(int x, int y, int z, int w, short oldId, short newId);
    }

    private final long seed;
    private final HyperGenerator generator;
    private final ConcurrentHashMap<Long, HyperChunk> chunks = new ConcurrentHashMap<>();
    private final Map<Long, int[]> pendingDiffs = new ConcurrentHashMap<>();
    private final List<ChangeListener> listeners = new CopyOnWriteArrayList<>();
    private volatile ChunkIO io;

    public HyperWorld(long seed, HyperGenerator generator) {
        this.seed = seed;
        this.generator = generator;
    }

    public static HyperWorld standard(long seed) {
        return new HyperWorld(seed, new StandardHyperGenerator(seed));
    }

    public long seed() { return seed; }
    public HyperGenerator generator() { return generator; }
    public void setStorage(ChunkIO io) { this.io = io; }
    public ChunkIO storage() { return io; }
    public void addListener(ChangeListener l) { listeners.add(l); }

    // ------------------------------------------------------------------ keys

    public static boolean validCy(int cy) { return cy >= 0 && cy < SECTIONS_Y; }

    /** Packs 4 chunk coordinates in 64 bits: 20 bits each for x, z, w and 4 bits for y. */
    public static long key(int cx, int cy, int cz, int cw) {
        return ((long) (cx & 0xFFFFF)) | ((long) (cz & 0xFFFFF) << 20) | ((long) (cw & 0xFFFFF) << 40)
            | ((long) (cy & 0xF) << 60);
    }

    public static int keyX(long k) { return (int) (k << 44 >> 44); }
    public static int keyZ(long k) { return (int) (k << 24 >> 44); }
    public static int keyW(long k) { return (int) (k << 4 >> 44); }
    public static int keyY(long k) { return (int) (k >>> 60); }

    // ------------------------------------------------------------------ chunks

    /** Loads (from disk / pending sync data) or generates the chunk. */
    public HyperChunk chunk(int cx, int cy, int cz, int cw) {
        if (!validCy(cy)) throw new IllegalArgumentException("cy out of range: " + cy);
        long k = key(cx, cy, cz, cw);
        HyperChunk c = chunks.get(k);
        if (c == null) c = chunks.computeIfAbsent(k, kk -> create(cx, cy, cz, cw));
        c.lastAccessNanos = System.nanoTime();
        return c;
    }

    public HyperChunk peek(int cx, int cy, int cz, int cw) {
        return chunks.get(key(cx, cy, cz, cw));
    }

    public HyperChunk peek(long key) { return chunks.get(key); }

    private HyperChunk create(int cx, int cy, int cz, int cw) {
        HyperChunk c = new HyperChunk(cx, cy, cz, cw);
        ChunkIO store = io;
        if (store != null && store.load(c)) {
            c.setModified(true);
            return c;
        }
        generator.generate(c);
        int[] diff = pendingDiffs.get(key(cx, cy, cz, cw));
        if (diff != null) {
            applyDiff(c, diff);
            c.setModified(true);
        }
        return c;
    }

    public Collection<HyperChunk> loadedChunks() { return chunks.values(); }
    public int loadedCount() { return chunks.size(); }

    // ------------------------------------------------------------------ blocks

    public short getBlock(int x, int y, int z, int w) {
        if (y < 0) return HyperBlocks.BEDROCK;
        if (y >= HEIGHT) return HyperBlocks.AIR;
        HyperChunk c = chunk(x >> 4, y >> 4, z >> 4, w >> 4);
        return c.get(x & 15, y & 15, z & 15, w & 15);
    }

    public BlockProps getProps(int x, int y, int z, int w) { return HyperBlocks.get(getBlock(x, y, z, w)); }

    /** @return true if the block changed */
    public boolean setBlock(int x, int y, int z, int w, short id) {
        if (y < 0 || y >= HEIGHT) return false;
        HyperChunk c = chunk(x >> 4, y >> 4, z >> 4, w >> 4);
        int lx = x & 15, ly = y & 15, lz = z & 15, lw = w & 15;
        short old = c.get(lx, ly, lz, lw);
        if (!c.set(HyperChunk.index(lx, ly, lz, lw), id)) return false;
        c.setModified(true);
        c.setDirty(true);
        // exposure of neighbouring chunks depends on border blocks
        int[] l = {lx, ly, lz, lw};
        int[] ci = {c.cx, c.cy, c.cz, c.cw};
        for (int a = 0; a < 4; a++) {
            for (int side = 0; side < 2; side++) {
                boolean edge = side == 0 ? l[a] == 0 : l[a] == 15;
                if (!edge) continue;
                int[] n = ci.clone();
                n[a] += side == 0 ? -1 : 1;
                if (!validCy(n[1])) continue;
                HyperChunk nc = peek(n[0], n[1], n[2], n[3]);
                if (nc != null) nc.bumpRevision();
            }
        }
        for (ChangeListener cl : listeners) cl.onBlockChanged(x, y, z, w, old, id);
        return true;
    }

    // ------------------------------------------------------------------ sync (diffs vs. generated baseline)

    /** Sparse diff {index<<16 | id} between a chunk and its deterministic baseline. */
    public int[] computeDiff(HyperChunk c) {
        HyperChunk base = new HyperChunk(c.cx, c.cy, c.cz, c.cw);
        generator.generate(base);
        int[] out = new int[256];
        int n = 0;
        for (int i = 0; i < HyperChunk.VOLUME; i++) {
            short a = c.get(i), b = base.get(i);
            if (a != b) {
                if (n == out.length) out = java.util.Arrays.copyOf(out, n * 2);
                out[n++] = (i << 16) | (a & 0xFFFF);
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }

    public void applyDiff(HyperChunk c, int[] diff) {
        for (int e : diff) c.set(e >>> 16, (short) (e & 0xFFFF));
    }

    /** Client side: remember a server diff, applied now if the chunk is loaded or on first load otherwise. */
    public void queueDiff(long key, int[] diff) {
        pendingDiffs.put(key, diff);
        HyperChunk c = chunks.get(key);
        if (c != null) {
            applyDiff(c, diff);
            c.setModified(true);
        }
    }

    // ------------------------------------------------------------------ unloading & saving

    /** Saves every dirty chunk. Returns number written. */
    public int saveAll() {
        ChunkIO store = io;
        if (store == null) return 0;
        int n = 0;
        for (HyperChunk c : chunks.values()) {
            if (c.isDirty()) {
                store.save(c);
                c.setDirty(false);
                n++;
            }
        }
        return n;
    }

    /**
     * Unloads chunks not accessed for {@code idleNanos}. Dirty chunks are saved first; on clients modified chunks
     * are retained (their edits only exist in memory and in the server's diff stream).
     */
    public int unloadIdle(long idleNanos, boolean keepModified) {
        long now = System.nanoTime();
        int n = 0;
        for (var it = chunks.entrySet().iterator(); it.hasNext(); ) {
            HyperChunk c = it.next().getValue();
            if (now - c.lastAccessNanos < idleNanos) continue;
            if (c.isModified() && keepModified) continue;
            if (c.isDirty() && io != null) { io.save(c); c.setDirty(false); }
            it.remove();
            n++;
        }
        return n;
    }

    /** Keys of every chunk that differs from the baseline (loaded + persisted). */
    public java.util.Set<Long> modifiedKeys() {
        java.util.Set<Long> s = new java.util.HashSet<>();
        for (HyperChunk c : chunks.values()) if (c.isModified()) s.add(c.key());
        ChunkIO store = io;
        if (store != null) s.addAll(store.listKeys());
        return s;
    }
}
