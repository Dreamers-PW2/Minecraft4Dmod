package dev.hyperslice.client.render;

import dev.hyperslice.HypersliceConfig;
import dev.hyperslice.client.ClientEntity;
import dev.hyperslice.client.ClientHyper;
import dev.hyperslice.entity.EntityDef;
import dev.hyperslice.math.ParallelotopeSlicer;
import dev.hyperslice.world.HyperWorld;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.util.math.Vec3d;

/** Optional in-world debug visuals: 4D chunk boundaries as they cut the slice, and entity hit-boxes. */
final class DebugGeometry {
    private static final ParallelotopeSlicer SLICER = new ParallelotopeSlicer();

    private DebugGeometry() {}

    static void render(WorldRenderContext ctx) {
        HypersliceConfig cfg = HypersliceConfig.get();
        if (!cfg.debugHud && !cfg.debugChunkBounds && !cfg.debugHitboxes) return;
        if (ctx.consumers() == null) return;
        VertexConsumer vc = ctx.consumers().getBuffer(RenderLayer.getLines());
        Vec3d cam = ctx.camera().getPos();

        if (cfg.debugChunkBounds && ClientHyper.mesher != null) {
            SliceMesher.MeshSet set = ClientHyper.mesher.displayed();
            if (set != null) {
                SliceRenderer.LineSink sink = new SliceRenderer.LineSink(vc, ctx.matrixStack(), cam, 1f, 0.8f, 0.1f, 0.7f);
                double[] origin = new double[4];
                double[] axes = new double[16];
                axes[0] = axes[5] = axes[10] = axes[15] = 16;
                int shown = 0;
                for (SliceMesher.Batch b : set.batches.values()) {
                    double dx = b.bx - cam.x, dz = b.bz - cam.z;
                    if (dx * dx + dz * dz > 96 * 96 || shown > 300) continue;
                    for (long k : b.chunkKeys()) {
                        origin[0] = HyperWorld.keyX(k) * 16; origin[1] = HyperWorld.keyY(k) * 16;
                        origin[2] = HyperWorld.keyZ(k) * 16; origin[3] = HyperWorld.keyW(k) * 16;
                        int cy = HyperWorld.keyY(k);
                        sink.g = 0.5f + 0.1f * (cy & 3);
                        SLICER.slice(origin, axes, ClientHyper.frame, 0xFF, sink);
                        shown++;
                    }
                }
            }
        }
        if (cfg.debugHitboxes) {
            SliceRenderer.LineSink sink = new SliceRenderer.LineSink(vc, ctx.matrixStack(), cam, 0.2f, 1f, 1f, 0.9f);
            double[] origin = new double[4];
            double[] axes = new double[16];
            long tick = ClientHyper.tickCount();
            for (ClientEntity ce : ClientHyper.entities.values()) {
                EntityDef d = ce.e.def;
                double[] p = ce.lerp(tick, ctx.tickDelta());
                java.util.Arrays.fill(axes, 0);
                axes[0] = d.width; axes[5] = d.height; axes[10] = d.width; axes[15] = d.wThickness;
                origin[0] = p[0] - d.width / 2; origin[1] = p[1]; origin[2] = p[2] - d.width / 2; origin[3] = p[3] - d.wThickness / 2;
                SLICER.slice(origin, axes, ClientHyper.frame, 0xFF, sink);
            }
        }
    }
}
