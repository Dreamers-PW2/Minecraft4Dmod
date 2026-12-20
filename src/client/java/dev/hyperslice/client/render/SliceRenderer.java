package dev.hyperslice.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.hyperslice.HypersliceConfig;
import dev.hyperslice.client.ClientHyper;
import dev.hyperslice.math.ParallelotopeSlicer;
import dev.hyperslice.math.PolygonSink;
import dev.hyperslice.math.SliceFrame;
import dev.hyperslice.physics.SlicePicker;
import dev.hyperslice.world.BlockProps;
import dev.hyperslice.world.HyperBlocks;
import dev.hyperslice.world.HyperWorld;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Draws the sliced world: terrain batches (solid/cutout, then translucent), outlines and debug geometry. */
public final class SliceRenderer {
    private SliceRenderer() {}

    public static void init() {
        WorldRenderEvents.START.register(ctx -> {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientHyper.frameStart(mc, ctx.tickDelta());
            if (!ClientHyper.active || ClientHyper.mesher == null) return;
            Vec3d cam = ctx.camera().getPos();
            HypersliceConfig cfg = HypersliceConfig.get();
            int chunks = cfg.renderDistanceChunks > 0 ? cfg.renderDistanceChunks : mc.options.getClampedViewDistance();
            boolean rotating = ClientHyper.smoother.isAnimating() || ClientHyper.frameChangedThisFrame;
            ClientHyper.mesher.update(ClientHyper.frame, cam.x, cam.y, cam.z, chunks * 16.0, rotating);
        });
        WorldRenderEvents.BEFORE_ENTITIES.register(ctx -> drawTerrain(ctx, false));
        WorldRenderEvents.AFTER_ENTITIES.register(ctx -> {
            if (!ClientHyper.active || ClientHyper.world == null) return;
            EntitySliceRenderer.render(ctx);
            drawOutline(ctx);
            DebugGeometry.render(ctx);
        });
        WorldRenderEvents.AFTER_TRANSLUCENT.register(ctx -> drawTerrain(ctx, true));
    }

    private static void drawTerrain(WorldRenderContext ctx, boolean translucent) {
        if (!ClientHyper.active || ClientHyper.mesher == null) return;
        SliceMesher.MeshSet set = ClientHyper.mesher.displayed();
        if (set == null || set.batches.isEmpty()) return;
        Vec3d cam = ctx.camera().getPos();
        MatrixStack ms = ctx.matrixStack();
        Matrix4f proj = ctx.projectionMatrix();
        List<SliceMesher.Batch> list = new ArrayList<>(set.batches.size());
        for (SliceMesher.Batch b : set.batches.values()) {
            if (translucent ? b.translucent != null : b.solid != null) list.add(b);
        }
        if (list.isEmpty()) return;
        if (translucent && HypersliceConfig.get().geometryQuality > 0) {
            list.sort(Comparator.comparingDouble((SliceMesher.Batch b) -> -dist2(b, cam)));
        }
        RenderLayer layer = translucent ? RenderLayer.getTranslucent() : RenderLayer.getCutoutMipped();
        layer.startDrawing();
        ShaderProgram shader = RenderSystem.getShader();
        for (SliceMesher.Batch b : list) {
            VertexBuffer vb = translucent ? b.translucent : b.solid;
            ms.push();
            ms.translate(b.bx - cam.x, b.by - cam.y, b.bz - cam.z);
            vb.bind();
            vb.draw(ms.peek().getPositionMatrix(), proj, shader);
            ms.pop();
        }
        VertexBuffer.unbind();
        layer.endDrawing();
    }

    private static double dist2(SliceMesher.Batch b, Vec3d cam) {
        double dx = b.bx - cam.x, dy = b.by - cam.y, dz = b.bz - cam.z;
        return dx * dx + dy * dy + dz * dz;
    }

    // ------------------------------------------------------------------ lines

    /** Draws polygon edges as lines (outlines, debug boxes). Coordinates are slice space, drawn camera-relative. */
    public static final class LineSink implements PolygonSink {
        private final VertexConsumer vc;
        private final Matrix4f pm;
        private final Matrix3f nm;
        private final Vec3d cam;
        public float r, g, b, a;
        public int polys, verts;

        public LineSink(VertexConsumer vc, MatrixStack ms, Vec3d cam, float r, float g, float b, float a) {
            this.vc = vc;
            this.pm = ms.peek().getPositionMatrix();
            this.nm = ms.peek().getNormalMatrix();
            this.cam = cam;
            this.r = r; this.g = g; this.b = b; this.a = a;
        }

        @Override
        public void polygon(int cell, int n, double[] p, double[] uv, double nx, double ny, double nz) {
            polys++;
            verts += n;
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                double dx = p[j * 3] - p[i * 3], dy = p[j * 3 + 1] - p[i * 3 + 1], dz = p[j * 3 + 2] - p[i * 3 + 2];
                double l = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (l < 1e-9) continue;
                dx /= l; dy /= l; dz /= l;
                vc.vertex(pm, (float) (p[i * 3] - cam.x), (float) (p[i * 3 + 1] - cam.y), (float) (p[i * 3 + 2] - cam.z))
                    .color(r, g, b, a).normal(nm, (float) dx, (float) dy, (float) dz).next();
                vc.vertex(pm, (float) (p[j * 3] - cam.x), (float) (p[j * 3 + 1] - cam.y), (float) (p[j * 3 + 2] - cam.z))
                    .color(r, g, b, a).normal(nm, (float) dx, (float) dy, (float) dz).next();
            }
        }
    }

    private static void drawOutline(WorldRenderContext ctx) {
        SlicePicker.Hit h = ClientHyper.blockHit;
        if (h == null || ctx.consumers() == null) return;
        BlockProps p = HyperBlocks.get(h.block);
        double[] origin = {h.bx + p.minX, h.by + p.minY, h.bz + p.minZ, h.bw};
        double[] axes = new double[16];
        axes[0] = p.maxX - p.minX; axes[5] = p.maxY - p.minY; axes[10] = p.maxZ - p.minZ; axes[15] = 1;
        float prog = Math.min(1f, ClientHyper.miningProgress);
        LineSink sink = new LineSink(ctx.consumers().getBuffer(RenderLayer.getLines()), ctx.matrixStack(), ctx.camera().getPos(),
            0.1f + prog * 0.9f, 0.1f * (1 - prog), 0.1f * (1 - prog), 0.8f);
        new ParallelotopeSlicer().slice(origin, axes, ClientHyper.frame, 0xFF, sink);
    }
}
