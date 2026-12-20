package dev.hyperslice.api;

import dev.hyperslice.entity.EntityDef;
import dev.hyperslice.entity.EntityDefs;
import dev.hyperslice.world.BlockProps;
import dev.hyperslice.world.HyperBlocks;
import dev.hyperslice.world.HyperGenerator;
import net.minecraft.block.Block;
import net.minecraft.registry.Registries;

import java.util.function.LongFunction;

/**
 * Entry points for other mods. Implement {@link HyperslicePlugin} and declare it in your fabric.mod.json:
 * <pre>
 *   "entrypoints": { "hyperslice": ["your.mod.YourPlugin"] }
 * </pre>
 * Everything here is optional: mod blocks are picked up automatically from the block registry (flags and bounding
 * box derive from their block state) and unknown entity types get a hit-box based hyper-box body.
 */
public final class HypersliceApi {
    private static volatile LongFunction<HyperGenerator> generatorFactory;

    private HypersliceApi() {}

    /** Overrides the 4D properties of a block (shape/flags) when the automatic derivation is not good enough. */
    public static BlockProps registerBlock(Block block, int flags, float minX, float minY, float minZ,
                                           float maxX, float maxY, float maxZ) {
        return HyperBlocks.register(Registries.BLOCK.getId(block).toString(), flags, minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** Registers a hyper-box body for an entity type id (e.g. "mymod:golem"). */
    public static void registerEntityBody(EntityDef def) { EntityDefs.register(def); }

    /** Replaces the terrain generator for all hyper worlds (world-generation mods hook in here). */
    public static void setGeneratorFactory(LongFunction<HyperGenerator> factory) { generatorFactory = factory; }

    public static LongFunction<HyperGenerator> generatorFactory() { return generatorFactory; }
}
