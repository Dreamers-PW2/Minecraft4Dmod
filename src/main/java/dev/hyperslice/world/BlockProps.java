package dev.hyperslice.world;

/**
 * Minecraft-independent description of a 4D block type. The Minecraft layer registers every vanilla (and modded)
 * block here with flags/shape derived from its BlockState; the core only needs these properties.
 *
 * The shape is the block's bounding box inside its unit hypercube for the X/Y/Z axes. Along W every block spans the
 * whole [0,1] cell ("blocks are hypercubes / hyper-prisms"). Non-box shapes (stairs, fences, ...) fall back to their
 * bounding box - the documented fallback for custom block models.
 */
public final class BlockProps {
    public static final int OPAQUE = 1;        // hides neighbouring faces
    public static final int COLLIDABLE = 2;    // blocks movement
    public static final int LIQUID = 4;
    public static final int CLIMBABLE = 8;
    public static final int CUTOUT = 16;       // alpha-tested (leaves, glass panes...)
    public static final int TRANSLUCENT = 32;  // alpha-blended (water, stained glass...)
    public static final int FULL_CUBE = 64;    // shape is exactly the unit cube
    public static final int CULL_SAME = 128;   // hide faces between two blocks of the same type (water, glass)
    public static final int EMISSIVE = 256;    // full-bright light

    public static final int SOLID = OPAQUE | COLLIDABLE | FULL_CUBE;

    public final short id;
    public final String name;
    public final int flags;
    public final float minX, minY, minZ, maxX, maxY, maxZ;

    BlockProps(short id, String name, int flags, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        this.id = id;
        this.name = name;
        this.flags = flags;
        this.minX = minX; this.minY = minY; this.minZ = minZ;
        this.maxX = maxX; this.maxY = maxY; this.maxZ = maxZ;
    }

    public boolean has(int f) { return (flags & f) != 0; }
    public boolean isOpaqueFull() { return (flags & (OPAQUE | FULL_CUBE)) == (OPAQUE | FULL_CUBE); }
    public boolean isAir() { return id == 0; }
    public boolean collidable() { return (flags & COLLIDABLE) != 0; }
    public boolean liquid() { return (flags & LIQUID) != 0; }
    public boolean fullCube() { return (flags & FULL_CUBE) != 0; }
}
