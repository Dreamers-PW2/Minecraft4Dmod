package dev.hyperslice.world;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry of 4D block types: a compact {@code short} id per block, stable only within one session.
 * Saved data and network messages always carry block *names* (palettes), never raw ids.
 *
 * A few built-ins used by the terrain generator are registered here so the core is testable without Minecraft;
 * the Minecraft layer registers all remaining vanilla/modded blocks at startup via
 * {@link #register(String, int, float, float, float, float, float, float)}.
 */
public final class HyperBlocks {
    private static final Map<String, BlockProps> BY_NAME = new ConcurrentHashMap<>();
    private static volatile BlockProps[] table = new BlockProps[512];
    private static int next = 0;

    public static final short AIR = reg("minecraft:air", 0);
    public static final short STONE = reg("minecraft:stone", BlockProps.SOLID);
    public static final short DEEPSLATE = reg("minecraft:deepslate", BlockProps.SOLID);
    public static final short BEDROCK = reg("minecraft:bedrock", BlockProps.SOLID);
    public static final short DIRT = reg("minecraft:dirt", BlockProps.SOLID);
    public static final short GRASS_BLOCK = reg("minecraft:grass_block", BlockProps.SOLID);
    public static final short SAND = reg("minecraft:sand", BlockProps.SOLID);
    public static final short GRAVEL = reg("minecraft:gravel", BlockProps.SOLID);
    public static final short SNOW_BLOCK = reg("minecraft:snow_block", BlockProps.SOLID);
    public static final short WATER = reg("minecraft:water",
        BlockProps.LIQUID | BlockProps.TRANSLUCENT | BlockProps.FULL_CUBE | BlockProps.CULL_SAME);
    public static final short OAK_LOG = reg("minecraft:oak_log", BlockProps.SOLID);
    public static final short OAK_LEAVES = reg("minecraft:oak_leaves",
        BlockProps.COLLIDABLE | BlockProps.CUTOUT | BlockProps.FULL_CUBE);
    public static final short COAL_ORE = reg("minecraft:coal_ore", BlockProps.SOLID);
    public static final short IRON_ORE = reg("minecraft:iron_ore", BlockProps.SOLID);
    public static final short STONE_BRICKS = reg("minecraft:stone_bricks", BlockProps.SOLID);
    public static final short OBSIDIAN = reg("minecraft:obsidian", BlockProps.SOLID);
    public static final short GLOWSTONE = reg("minecraft:glowstone", BlockProps.SOLID | BlockProps.EMISSIVE);

    private HyperBlocks() {}

    private static short reg(String name, int flags) {
        return register(name, flags, 0, 0, 0, 1, 1, 1).id;
    }

    /** Registers (or returns the existing) block type with the given name. Thread-safe. */
    public static synchronized BlockProps register(String name, int flags,
                                                   float minX, float minY, float minZ,
                                                   float maxX, float maxY, float maxZ) {
        BlockProps old = BY_NAME.get(name);
        if (old != null) return old;
        if (next >= Short.MAX_VALUE) throw new IllegalStateException("too many 4D block types");
        BlockProps p = new BlockProps((short) next, name, flags, minX, minY, minZ, maxX, maxY, maxZ);
        BlockProps[] t = table;
        if (next >= t.length) {
            BlockProps[] n = new BlockProps[t.length * 2];
            System.arraycopy(t, 0, n, 0, t.length);
            t = n;
        }
        t[next++] = p;
        table = t;
        BY_NAME.put(name, p);
        return p;
    }

    public static BlockProps get(short id) {
        BlockProps[] t = table;
        BlockProps p = id >= 0 && id < t.length ? t[id] : null;
        return p != null ? p : t[0];
    }

    /** Id for a block name, or -1 when unknown (e.g. a mod that was removed). */
    public static short idOf(String name) {
        BlockProps p = BY_NAME.get(name);
        return p == null ? -1 : p.id;
    }

    public static BlockProps byName(String name) { return BY_NAME.get(name); }

    public static int count() { return next; }

    public static String nameOf(short id) { return get(id).name; }
}
