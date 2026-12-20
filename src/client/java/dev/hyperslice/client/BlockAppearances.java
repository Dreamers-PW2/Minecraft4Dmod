package dev.hyperslice.client;

import dev.hyperslice.bridge.BlockBridge;
import dev.hyperslice.world.BlockProps;
import dev.hyperslice.world.HyperBlocks;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandler;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandlerRegistry;
import net.minecraft.block.BlockState;
import net.minecraft.block.FluidBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.Sprite;
import net.minecraft.fluid.FluidState;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Texture/tint lookup for the 8 facets of a 4D block, taken from the block's baked model of the active resource packs.
 * X/Y/Z facets use the matching vanilla face (so a grass block keeps its grass top, dirt bottom and grass-side), the
 * facets along W use the side texture. Because this reads the baked model, resource packs, CTM-less custom models and
 * modded blocks work without any per-block code.
 */
public final class BlockAppearances {
    public static final class App {
        public final float[] uv = new float[32]; // per cell: u0, v0, u1, v1
        public final int[] tint = new int[8];    // RGB or -1
        public boolean translucent;
        public float alpha = 1f;
        public boolean emissive;
    }

    private static final ConcurrentHashMap<Short, App> CACHE = new ConcurrentHashMap<>();
    private static final Direction[] CELL_DIR = {
        Direction.WEST, Direction.EAST, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH,
        Direction.SOUTH, Direction.SOUTH}; // cells 6,7 are the W facets: use the side texture

    private BlockAppearances() {}

    public static void clear() { CACHE.clear(); }

    public static App get(short id) { return CACHE.computeIfAbsent(id, BlockAppearances::build); }

    private static void set(App a, int cell, Sprite s, int tint) {
        float du = (s.getMaxU() - s.getMinU()) * 0.002f, dv = (s.getMaxV() - s.getMinV()) * 0.002f;
        a.uv[cell * 4] = s.getMinU() + du;
        a.uv[cell * 4 + 1] = s.getMinV() + dv;
        a.uv[cell * 4 + 2] = s.getMaxU() - du;
        a.uv[cell * 4 + 3] = s.getMaxV() - dv;
        a.tint[cell] = tint;
    }

    private static App build(short id) {
        MinecraftClient mc = MinecraftClient.getInstance();
        BlockProps props = HyperBlocks.get(id);
        App a = new App();
        a.emissive = props.has(BlockProps.EMISSIVE);
        BlockState state = BlockBridge.stateOf(id);
        try {
            if (state.getBlock() instanceof FluidBlock fb) {
                FluidState fs = fb.getFluidState(state);
                FluidRenderHandler h = FluidRenderHandlerRegistry.INSTANCE.get(fs.getFluid());
                Sprite sprite = h.getFluidSprites(null, null, fs)[0];
                int color = -1;
                try { color = h.getFluidColor(null, null, fs); } catch (Throwable t) { color = props.name.endsWith("water") ? 0x3F76E4 : -1; }
                for (int c = 0; c < 8; c++) set(a, c, sprite, color & 0xFFFFFF);
                a.translucent = RenderLayers.getFluidLayer(fs) == RenderLayer.getTranslucent();
                a.alpha = a.translucent ? 0.75f : 1f;
                if (color == -1) for (int c = 0; c < 8; c++) a.tint[c] = -1;
                return a;
            }
            BakedModel model = mc.getBlockRenderManager().getModel(state);
            Random rnd = Random.create(42);
            for (int c = 0; c < 8; c++) {
                Direction d = CELL_DIR[c];
                List<BakedQuad> q = model.getQuads(state, d, rnd);
                if (q.isEmpty()) q = model.getQuads(state, null, rnd);
                if (q.isEmpty()) {
                    set(a, c, model.getParticleSprite(), -1);
                } else {
                    BakedQuad quad = q.get(0);
                    for (BakedQuad cand : q) if (cand.getFace() == d) { quad = cand; break; }
                    int ti = quad.getColorIndex();
                    int tint = ti >= 0 ? mc.getBlockColors().getColor(state, null, null, ti) : -1;
                    set(a, c, quad.getSprite(), tint == -1 ? -1 : tint & 0xFFFFFF);
                }
            }
            a.translucent = RenderLayers.getBlockLayer(state) == RenderLayer.getTranslucent();
            a.alpha = a.translucent ? 0.8f : 1f;
        } catch (Throwable t) {
            Sprite s = mc.getBlockRenderManager().getModels().getModelParticleSprite(state);
            for (int c = 0; c < 8; c++) set(a, c, s, -1);
        }
        return a;
    }
}
