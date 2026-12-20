package dev.hyperslice.world;

/**
 * Default 4D terrain: a height field over (x, z, w) built from 4D gradient noise, plus
 * <ul>
 *   <li>tunnel-sheet caves: intersections of two noise iso-surfaces (2D sheets in 4D, tunnels in every 3D slice),</li>
 *   <li>4D ore pockets, beaches, sea, snow caps,</li>
 *   <li>trees with trunks along Y and leaf "hyper-balls" (radius 2 in x, y, z AND w),</li>
 *   <li>"Tesseract Ruins": hollow 9x9x9x9 stone-brick hypercube shells with doors on the X, Z and W facets and a
 *       levitating glowstone core. They extend through W and are placed deterministically on a coarse grid.</li>
 * </ul>
 * Terrain is continuous in all four axes because every feature is a smooth function of (x, y, z, w) or a
 * deterministic hash on a 4D grid. Features that cross chunk borders are re-derived by each chunk independently
 * (no cross-chunk state), which makes generation order-independent and thread-safe.
 */
public final class StandardHyperGenerator implements HyperGenerator {
    public static final int SEA_LEVEL = 34;
    private static final int STRUCT_CELL = 192;
    private static final int RUIN_R = 4;

    private final long seed;
    private final Noise4D base, detail, cave1, cave2, cheese;

    public StandardHyperGenerator(long seed) {
        this.seed = seed;
        this.base = new Noise4D(seed);
        this.detail = new Noise4D(seed ^ 0x5DEECE66DL);
        this.cave1 = new Noise4D(seed + 101);
        this.cave2 = new Noise4D(seed + 202);
        this.cheese = new Noise4D(seed + 303);
    }

    @Override
    public int surfaceHeight(int x, int z, int w) {
        double n = base.fbm(x * 0.0085, 17.3, z * 0.0085, w * 0.0085, 4);
        double d = detail.noise(x * 0.045, 3.1, z * 0.045, w * 0.045);
        return (int) Math.floor(38 + n * 30 + d * 3.5);
    }

    private static long hash(long seed, int x, int y, int z, int w) {
        long h = seed;
        h = mix(h ^ (x * 0x9E3779B97F4A7C15L));
        h = mix(h ^ (y * 0xC2B2AE3D27D4EB4FL));
        h = mix(h ^ (z * 0x165667B19E3779F9L));
        h = mix(h ^ (w * 0x27D4EB2F165667C5L));
        return h;
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    @Override
    public void generate(HyperChunk c) {
        int bx = c.cx << 4, by = c.cy << 4, bz = c.cz << 4, bw = c.cw << 4;
        short[] arr = new short[HyperChunk.VOLUME];
        boolean any = false;
        if (by < 96) {
            int[] heights = new int[16 * 16 * 16];
            for (int lw = 0; lw < 16; lw++)
                for (int lz = 0; lz < 16; lz++)
                    for (int lx = 0; lx < 16; lx++)
                        heights[lx | (lz << 4) | (lw << 8)] = surfaceHeight(bx + lx, bz + lz, bw + lw);
            for (int lw = 0; lw < 16; lw++)
                for (int lz = 0; lz < 16; lz++)
                    for (int lx = 0; lx < 16; lx++) {
                        int h = heights[lx | (lz << 4) | (lw << 8)];
                        int top = Math.max(h, SEA_LEVEL);
                        if (by > top) continue;
                        int x = bx + lx, z = bz + lz, w = bw + lw;
                        for (int ly = 0; ly < 16; ly++) {
                            int y = by + ly;
                            if (y > top) break;
                            short id = terrainBlock(x, y, z, w, h);
                            if (id != 0) {
                                arr[HyperChunk.index(lx, ly, lz, lw)] = id;
                                any = true;
                            }
                        }
                    }
            any |= trees(arr, bx, by, bz, bw);
        }
        any |= ruins(arr, bx, by, bz, bw);
        if (any) c.fill(arr); else c.setUniform(HyperBlocks.AIR);
    }

    private short terrainBlock(int x, int y, int z, int w, int h) {
        if (y == 0) return HyperBlocks.BEDROCK;
        if (y > h) return y <= SEA_LEVEL ? HyperBlocks.WATER : HyperBlocks.AIR;
        int depth = h - y;
        boolean beach = h <= SEA_LEVEL + 1;
        if (depth > 4 && y > 5) {
            // tunnel sheets + large caverns, only well below the surface
            double a = cave1.noise(x * 0.05, y * 0.07, z * 0.05, w * 0.05);
            double b = cave2.noise(x * 0.05 + 40, y * 0.07, z * 0.05, w * 0.05);
            if (Math.abs(a) < 0.075 && Math.abs(b) < 0.075) return HyperBlocks.AIR;
            if (y < 30 && cheese.noise(x * 0.022, y * 0.03, z * 0.022, w * 0.022) > 0.46) return HyperBlocks.AIR;
        }
        if (depth == 0) {
            if (beach) return h <= SEA_LEVEL - 4 ? HyperBlocks.GRAVEL : HyperBlocks.SAND;
            if (h >= 56) return HyperBlocks.SNOW_BLOCK;
            if (h >= 52) return HyperBlocks.STONE;
            return HyperBlocks.GRASS_BLOCK;
        }
        if (depth <= 3) {
            if (beach) return HyperBlocks.SAND;
            if (h >= 52) return HyperBlocks.STONE;
            return HyperBlocks.DIRT;
        }
        if (y < 10) return HyperBlocks.DEEPSLATE;
        long o = hash(seed ^ 0xABCDEF, x, y, z, w);
        int r = (int) ((o >>> 20) & 1023);
        if (y < 60 && r < 12) return HyperBlocks.COAL_ORE;
        if (y < 40 && r > 1016) return HyperBlocks.IRON_ORE;
        return HyperBlocks.STONE;
    }

    private static boolean put(short[] arr, int bx, int by, int bz, int bw, int x, int y, int z, int w,
                               short id, boolean overwrite) {
        int lx = x - bx, ly = y - by, lz = z - bz, lw = w - bw;
        if ((lx | ly | lz | lw) < 0 || lx > 15 || ly > 15 || lz > 15 || lw > 15) return false;
        int i = HyperChunk.index(lx, ly, lz, lw);
        if (!overwrite && arr[i] != 0) return false;
        arr[i] = id;
        return id != 0;
    }

    private boolean trees(short[] arr, int bx, int by, int bz, int bw) {
        boolean any = false;
        long salt = seed ^ 0x7EE5L;
        for (int w = bw - 3; w < bw + 19; w++)
            for (int z = bz - 3; z < bz + 19; z++)
                for (int x = bx - 3; x < bx + 19; x++) {
                    long h = hash(salt, x, 0, z, w);
                    if (((h >>> 8) & 0xFFFF) % 150 != 0) continue;
                    int gh = surfaceHeight(x, z, w);
                    if (gh <= SEA_LEVEL + 1 || gh >= 50) continue;
                    int trunk = 4 + (int) ((h >>> 40) % 3);
                    int topY = gh + trunk;
                    if (by + 15 < gh + 1 || by > topY + 3) continue;
                    for (int y = gh + 1; y <= topY; y++)
                        any |= put(arr, bx, by, bz, bw, x, y, z, w, HyperBlocks.OAK_LOG, true);
                    for (int dw = -2; dw <= 2; dw++)
                        for (int dz = -2; dz <= 2; dz++)
                            for (int dx = -2; dx <= 2; dx++)
                                for (int dy = -2; dy <= 2; dy++) {
                                    int d2 = dx * dx + dy * dy + dz * dz + dw * dw;
                                    if (d2 > 6) continue;
                                    int y = topY + dy;
                                    if (dx == 0 && dz == 0 && dw == 0 && y <= topY) continue;
                                    if (d2 == 6 && ((hash(salt + 1, x + dx, y, z + dz, w + dw) >>> 9) & 1) == 0) continue;
                                    any |= put(arr, bx, by, bz, bw, x + dx, y, z + dz, w + dw, HyperBlocks.OAK_LEAVES, false);
                                }
                }
        return any;
    }

    /** Placement of the ruin belonging to a coarse grid cell: {originX, groundY, originZ, originW} or null. */
    public int[] ruinAt(int cx, int cz, int cw) {
        long h = hash(seed ^ 0x52554E53L, cx, 0, cz, cw);
        if (((h >>> 10) & 0xFFFF) / 65536.0 > 0.34) return null;
        int ox = cx * STRUCT_CELL + 16 + (int) ((h >>> 26) % (STRUCT_CELL - 32));
        int oz = cz * STRUCT_CELL + 16 + (int) ((h >>> 36) % (STRUCT_CELL - 32));
        int ow = cw * STRUCT_CELL + 16 + (int) ((h >>> 46) % (STRUCT_CELL - 32));
        int gy = Math.max(surfaceHeight(ox, oz, ow), SEA_LEVEL + 1);
        return new int[] {ox, gy, oz, ow};
    }

    private boolean ruins(short[] arr, int bx, int by, int bz, int bw) {
        boolean any = false;
        int pad = RUIN_R + 1;
        for (int cw = Math.floorDiv(bw - pad, STRUCT_CELL); cw <= Math.floorDiv(bw + 15 + pad, STRUCT_CELL); cw++)
            for (int cz = Math.floorDiv(bz - pad, STRUCT_CELL); cz <= Math.floorDiv(bz + 15 + pad, STRUCT_CELL); cz++)
                for (int cx = Math.floorDiv(bx - pad, STRUCT_CELL); cx <= Math.floorDiv(bx + 15 + pad, STRUCT_CELL); cx++) {
                    int[] o = ruinAt(cx, cz, cw);
                    if (o == null) continue;
                    int ox = o[0], gy = o[1], oz = o[2], ow = o[3];
                    if (ox + RUIN_R < bx || ox - RUIN_R > bx + 15) continue;
                    if (oz + RUIN_R < bz || oz - RUIN_R > bz + 15) continue;
                    if (ow + RUIN_R < bw || ow - RUIN_R > bw + 15) continue;
                    if (gy - 6 > by + 15 || gy + 9 < by) continue;
                    for (int w = Math.max(bw, ow - RUIN_R); w <= Math.min(bw + 15, ow + RUIN_R); w++)
                        for (int z = Math.max(bz, oz - RUIN_R); z <= Math.min(bz + 15, oz + RUIN_R); z++)
                            for (int x = Math.max(bx, ox - RUIN_R); x <= Math.min(bx + 15, ox + RUIN_R); x++)
                                for (int y = Math.max(by, gy - 6); y <= Math.min(by + 15, gy + 9); y++) {
                                    short id = ruinBlock(x - ox, y - gy, z - oz, w - ow);
                                    if (id >= 0) any |= put(arr, bx, by, bz, bw, x, y, z, w, id, true);
                                }
                }
        return any;
    }

    /** Block of the Tesseract Ruin at offset (a,b,c,d) from its centre column; -1 = leave terrain untouched. */
    static short ruinBlock(int a, int b, int c, int d) {
        if (Math.abs(a) > RUIN_R || Math.abs(c) > RUIN_R || Math.abs(d) > RUIN_R) return -1;
        if (b < 0) return b >= -6 ? HyperBlocks.STONE_BRICKS : -1;
        int rb = b - RUIN_R;
        if (Math.abs(rb) > RUIN_R) return -1;
        int aa = Math.abs(a), ac = Math.abs(c), ad = Math.abs(d), ab = Math.abs(rb);
        int m = Math.max(Math.max(aa, ac), Math.max(ad, ab));
        if (m == RUIN_R) {
            boolean doorY = rb >= -3 && rb <= -1;
            if (aa == RUIN_R && doorY && ac <= 1 && ad <= 1) return HyperBlocks.AIR;
            if (ac == RUIN_R && doorY && aa <= 1 && ad <= 1) return HyperBlocks.AIR;
            if (ad == RUIN_R && doorY && aa <= 1 && ac <= 1) return HyperBlocks.AIR;
            int edges = (aa == RUIN_R ? 1 : 0) + (ac == RUIN_R ? 1 : 0) + (ad == RUIN_R ? 1 : 0) + (ab == RUIN_R ? 1 : 0);
            return edges >= 3 ? HyperBlocks.OBSIDIAN : HyperBlocks.STONE_BRICKS;
        }
        if (aa <= 1 && ac <= 1 && ad <= 1 && ab <= 1) return HyperBlocks.GLOWSTONE;
        return HyperBlocks.AIR;
    }

    /** Finds a dry, gentle spot near the origin at w = 0: {x, y(feet), z, w}. */
    public int[] findSpawn() {
        for (int r = 0; r < 2048; r += 4) {
            for (int i = 0; i < Math.max(1, r / 2); i++) {
                double ang = i * 2 * Math.PI / Math.max(1, r / 2);
                int x = (int) Math.round(Math.cos(ang) * r), z = (int) Math.round(Math.sin(ang) * r);
                int h = surfaceHeight(x, z, 0);
                if (h > SEA_LEVEL + 2 && h < 50) return new int[] {x, h + 1, z, 0};
            }
        }
        return new int[] {0, surfaceHeight(0, 0, 0) + 1, 0, 0};
    }
}
