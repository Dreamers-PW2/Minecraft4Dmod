package dev.hyperslice.world;

import java.util.Arrays;

/**
 * A 16x16x16x16 section of the 4D world (65,536 blocks).
 *
 * Storage adapts to content: a single value when uniform (most air / solid sections: ~0 bytes), a palette plus one
 * byte per block when the section has at most 256 distinct block types (64 KiB, the common case), and a flat short
 * array otherwise (128 KiB).
 *
 * Index layout: x | z<<4 | y<<8 | w<<12.
 */
public final class HyperChunk {
    public static final int SIZE = 16;
    public static final int VOLUME = SIZE * SIZE * SIZE * SIZE;

    public final int cx, cy, cz, cw;
    private short[] wide;     // non-null: flat storage
    private byte[] narrow;    // non-null: palette storage
    private short[] palette = new short[0];
    private int paletteSize;
    private short uniform;
    private volatile int revision;
    private volatile boolean modified; // differs from the generated baseline (needs syncing/persisting)
    private volatile boolean dirty;    // changed since last save
    volatile long lastAccessNanos = System.nanoTime();

    private int[] exposure;
    private int exposureRevision = -1;

    public HyperChunk(int cx, int cy, int cz, int cw) {
        this.cx = cx; this.cy = cy; this.cz = cz; this.cw = cw;
    }

    public static int index(int lx, int ly, int lz, int lw) {
        return lx | (lz << 4) | (ly << 8) | (lw << 12);
    }

    public short get(int idx) {
        byte[] n = narrow;
        if (n != null) return palette[n[idx] & 0xFF];
        short[] w = wide;
        return w != null ? w[idx] : uniform;
    }

    public short get(int lx, int ly, int lz, int lw) { return get(index(lx, ly, lz, lw)); }

    /** @return true if the stored value changed */
    public synchronized boolean set(int idx, short id) {
        if (narrow == null && wide == null) {
            if (uniform == id) return false;
            narrow = new byte[VOLUME];
            palette = new short[] {uniform, 0, 0, 0};
            paletteSize = 1;
        }
        if (narrow != null) {
            int pi = paletteIndex(id);
            if (pi < 0) {
                if (paletteSize == 256) {
                    widen();
                    return setWide(idx, id);
                }
                if (paletteSize == palette.length) palette = Arrays.copyOf(palette, Math.min(256, palette.length * 2));
                palette[paletteSize] = id;
                pi = paletteSize++;
            }
            if ((narrow[idx] & 0xFF) == pi) return false;
            narrow[idx] = (byte) pi;
            revision++;
            return true;
        }
        return setWide(idx, id);
    }

    private boolean setWide(int idx, short id) {
        if (wide[idx] == id) return false;
        wide[idx] = id;
        revision++;
        return true;
    }

    private int paletteIndex(short id) {
        for (int i = 0; i < paletteSize; i++) if (palette[i] == id) return i;
        return -1;
    }

    private void widen() {
        short[] w = new short[VOLUME];
        for (int i = 0; i < VOLUME; i++) w[i] = palette[narrow[i] & 0xFF];
        wide = w;
        narrow = null;
    }

    public boolean isUniform() { return narrow == null && wide == null; }
    public short uniformId() { return uniform; }
    public boolean isPalettised() { return narrow != null; }

    public synchronized void setUniform(short id) {
        wide = null;
        narrow = null;
        uniform = id;
        revision++;
    }

    /** Replaces the contents, picking the most compact representation. */
    public synchronized void fill(short[] data) {
        short[] pal = new short[16];
        int size = 0;
        byte[] n = new byte[VOLUME];
        boolean fits = true;
        int last = 0;
        for (int i = 0; i < VOLUME; i++) {
            short v = data[i];
            if (size > 0 && pal[last] == v) { n[i] = (byte) last; continue; }
            int pi = -1;
            for (int k = 0; k < size; k++) if (pal[k] == v) { pi = k; break; }
            if (pi < 0) {
                if (size == 256) { fits = false; break; }
                if (size == pal.length) pal = Arrays.copyOf(pal, size * 2);
                pal[size] = v;
                pi = size++;
            }
            last = pi;
            n[i] = (byte) pi;
        }
        if (fits && size == 1) {
            narrow = null; wide = null; uniform = pal[0];
        } else if (fits) {
            narrow = n; wide = null; palette = pal; paletteSize = size;
        } else {
            narrow = null; wide = data;
        }
        revision++;
    }

    public synchronized short[] copyBlocks() {
        short[] r = new short[VOLUME];
        if (narrow != null) for (int i = 0; i < VOLUME; i++) r[i] = palette[narrow[i] & 0xFF];
        else if (wide != null) System.arraycopy(wide, 0, r, 0, VOLUME);
        else Arrays.fill(r, uniform);
        return r;
    }

    /** Approximate heap footprint of the block data in bytes. */
    public int memoryBytes() { return narrow != null ? VOLUME : wide != null ? VOLUME * 2 : 0; }

    public boolean isEmpty() { return narrow == null && wide == null && uniform == HyperBlocks.AIR; }

    public int revision() { return revision; }
    public void touch() { lastAccessNanos = System.nanoTime(); }
    public void bumpRevision() { revision++; }
    public boolean isModified() { return modified; }
    public void setModified(boolean m) { modified = m; }
    public boolean isDirty() { return dirty; }
    public void setDirty(boolean d) { dirty = d; }
    public long key() { return HyperWorld.key(cx, cy, cz, cw); }

    /**
     * Cached list of (blockIndex << 8 | cellMask): blocks that have at least one visible facet. Computed lazily and
     * recomputed after any edit to this chunk or to a border block of a neighbour.
     */
    public int[] exposures(HyperWorld world) {
        int rev = revision;
        int[] e = exposure;
        if (e != null && exposureRevision == rev) return e;
        synchronized (this) {
            rev = revision;
            if (exposure != null && exposureRevision == rev) return exposure;
            int[] result = ChunkSurface.compute(world, this);
            exposure = result;
            exposureRevision = rev;
            return result;
        }
    }
}
