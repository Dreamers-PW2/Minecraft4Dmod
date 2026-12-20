package dev.hyperslice.world;

/**
 * Deterministic world generator for 4D chunks. Implementations must be pure functions of (seed, chunk coordinates)
 * and thread-safe, so the server and every client produce identical terrain and only edits have to be transmitted.
 */
public interface HyperGenerator {
    void generate(HyperChunk chunk);

    /** Terrain height (top solid block y) of the column at (x, z, w) before player modification. */
    int surfaceHeight(int x, int z, int w);
}
