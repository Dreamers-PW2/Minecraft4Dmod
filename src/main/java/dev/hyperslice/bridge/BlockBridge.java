package dev.hyperslice.bridge;

import dev.hyperslice.HypersliceMod;
import dev.hyperslice.world.BlockProps;
import dev.hyperslice.world.HyperBlocks;
import net.minecraft.block.*;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.EmptyBlockView;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Maps every Minecraft {@link Block} (vanilla and modded) onto a 4D block type of the core. Flags and the bounding box
 * come from the block's default state, so resource packs, data packs (block tags) and other mods' blocks work without
 * per-block code. Non-full shapes use their bounding box (documented fallback for custom block models).
 */
public final class BlockBridge {
    private static final Map<Block, Short> IDS = new IdentityHashMap<>();
    private static volatile Block[] blocks = new Block[2048];
    private static boolean done;

    private BlockBridge() {}

    public static synchronized void registerAll() {
        if (done) return;
        done = true;
        int n = 0;
        for (Block b : Registries.BLOCK) {
            if (register(b)) n++;
        }
        HypersliceMod.LOGGER.info("Registered {} block types as 4D hypercubes", n);
    }

    /** Registers one block; mods that add blocks late can call this themselves. */
    public static synchronized boolean register(Block b) {
        if (IDS.containsKey(b)) return true;
        BlockState s = b.getDefaultState();
        Identifier id = Registries.BLOCK.getId(b);
        String name = id.toString();
        if (s.isAir()) { IDS.put(b, (short) 0); return false; }
        try {
            BlockProps existing = HyperBlocks.byName(name);
            if (existing != null) { bind(b, existing); return true; }
            int f = 0;
            float[] sh = {0, 0, 0, 1, 1, 1};
            if (b instanceof FluidBlock) {
                f = BlockProps.LIQUID | BlockProps.FULL_CUBE | BlockProps.CULL_SAME;
                if (s.getFluidState().isIn(FluidTags.WATER)) f |= BlockProps.TRANSLUCENT;
                if (s.getLuminance() > 0) f |= BlockProps.EMISSIVE;
            } else {
                if (s.getRenderType() == BlockRenderType.INVISIBLE) { IDS.put(b, (short) 0); return false; }
                VoxelShape outline = s.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
                VoxelShape collision = s.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
                boolean full = !outline.isEmpty() && Block.isShapeFullCube(outline);
                if (!outline.isEmpty()) {
                    Box bb = outline.getBoundingBox();
                    sh = new float[] {(float) bb.minX, (float) bb.minY, (float) bb.minZ, (float) bb.maxX, (float) bb.maxY, (float) bb.maxZ};
                }
                if (!collision.isEmpty()) f |= BlockProps.COLLIDABLE;
                if (full) f |= BlockProps.FULL_CUBE;
                if (full && s.isOpaque()) f |= BlockProps.OPAQUE;
                if (b instanceof TransparentBlock) f |= BlockProps.CULL_SAME;
                if (s.isIn(BlockTags.CLIMBABLE)) f |= BlockProps.CLIMBABLE;
                if (s.getLuminance() > 0) f |= BlockProps.EMISSIVE;
            }
            bind(b, HyperBlocks.register(name, f, sh[0], sh[1], sh[2], sh[3], sh[4], sh[5]));
            return true;
        } catch (Throwable t) {
            // a block whose shape cannot be queried without a world: fall back to a plain solid cube
            HypersliceMod.LOGGER.debug("Falling back to full cube for {}: {}", name, t.toString());
            bind(b, HyperBlocks.register(name, BlockProps.SOLID, 0, 0, 0, 1, 1, 1));
            return true;
        }
    }

    private static void bind(Block b, BlockProps p) {
        IDS.put(b, p.id);
        Block[] arr = blocks;
        if (p.id >= arr.length) { arr = java.util.Arrays.copyOf(arr, Math.max(arr.length * 2, p.id + 1)); blocks = arr; }
        arr[p.id] = b;
    }

    public static short idOf(Block b) {
        Short s = IDS.get(b);
        if (s == null && !done) return 0;
        if (s == null) { register(b); s = IDS.get(b); }
        return s == null ? 0 : s;
    }

    public static Block blockOf(short id) {
        Block[] arr = blocks;
        if (id > 0 && id < arr.length && arr[id] != null) return arr[id];
        if (id > 0) {
            Block b = Registries.BLOCK.get(new Identifier(HyperBlocks.nameOf(id)));
            if (b != Blocks.AIR) return b;
        }
        return Blocks.AIR;
    }

    public static BlockState stateOf(short id) { return blockOf(id).getDefaultState(); }
}
