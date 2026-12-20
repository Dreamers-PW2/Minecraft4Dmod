package dev.hyperslice.world;

/**
 * Finds the blocks of a chunk that can contribute visible geometry: a block's 3D cell (facet) is hidden when the
 * neighbouring hypercube across that cell is an opaque full cube (or the same culled-translucent block). Because the
 * hidden cells are exactly the boundaries shared with solid neighbours, culling is independent of how the slice is
 * oriented, so this cache stays valid while the slice moves and rotates.
 */
final class ChunkSurface {
    private static final int[] DELTA = {1, 256, 16, 4096}; // index delta per axis x, y, z, w
    private static final int[] SHIFT = {0, 8, 4, 12};

    private ChunkSurface() {}

    static int[] compute(HyperWorld world, HyperChunk c) {
        if (c.isEmpty()) return new int[0];
        // neighbour chunks for the 8 cells (null = outside vertical range)
        HyperChunk[] nb = new HyperChunk[8];
        for (int cell = 0; cell < 8; cell++) {
            int a = cell >> 1, d = (cell & 1) == 1 ? 1 : -1;
            int nx = c.cx + (a == 0 ? d : 0), ny = c.cy + (a == 1 ? d : 0);
            int nz = c.cz + (a == 2 ? d : 0), nw = c.cw + (a == 3 ? d : 0);
            nb[cell] = HyperWorld.validCy(ny) ? world.chunk(nx, ny, nz, nw) : null;
        }
        boolean[] opaqueFull = new boolean[0];
        int[] out = new int[1024];
        int n = 0;
        for (int idx = 0; idx < HyperChunk.VOLUME; idx++) {
            short id = c.get(idx);
            if (id == 0) continue;
            BlockProps p = HyperBlocks.get(id);
            int mask = 0;
            for (int cell = 0; cell < 8; cell++) {
                int a = cell >> 1;
                boolean high = (cell & 1) == 1;
                int local = (idx >> SHIFT[a]) & 15;
                short nid;
                if (high ? local < 15 : local > 0) {
                    nid = c.get(high ? idx + DELTA[a] : idx - DELTA[a]);
                } else {
                    HyperChunk other = nb[cell];
                    if (other == null) {
                        // below the world = solid, above the world = air
                        boolean below = a == 1 && !high;
                        nid = below ? HyperBlocks.BEDROCK : HyperBlocks.AIR;
                    } else {
                        int nidx = high ? idx - 15 * DELTA[a] : idx + 15 * DELTA[a];
                        nid = other.get(nidx);
                    }
                }
                if (nid == 0) { mask |= 1 << cell; continue; }
                BlockProps np = HyperBlocks.get(nid);
                boolean hidden = false;
                if (p.fullCube() && np.isOpaqueFull()) hidden = true;
                else if (nid == id && p.has(BlockProps.CULL_SAME) && p.fullCube()) hidden = true;
                if (!hidden) mask |= 1 << cell;
            }
            if (mask != 0) {
                if (n == out.length) out = java.util.Arrays.copyOf(out, n * 2);
                out[n++] = (idx << 8) | mask;
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }
}
