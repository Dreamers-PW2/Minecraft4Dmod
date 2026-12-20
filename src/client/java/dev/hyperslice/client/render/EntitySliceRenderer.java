package dev.hyperslice.client.render;

import dev.hyperslice.HypersliceConfig;
import dev.hyperslice.client.ClientEntity;
import dev.hyperslice.client.ClientHyper;
import dev.hyperslice.entity.BodyPart;
import dev.hyperslice.entity.EntityDef;
import dev.hyperslice.math.ParallelotopeSlicer;
import dev.hyperslice.math.PolygonSink;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * Entities go through exactly the same slicing as blocks: every body part is a 4D hyper-box that is cut by the player's
 * hyperplane and drawn as the resulting polyhedron. A mob that is only partly inside the slice shows partial geometry,
 * one whose legs straddle it shows disconnected pieces, and it never pops in or out.
 */
public final class EntitySliceRenderer {
    private static final Identifier WHITE = new Identifier("hyperslice", "textures/misc/white.png");
    private static final ParallelotopeSlicer SLICER = new ParallelotopeSlicer();

    private EntitySliceRenderer() {}

    private static final class Sink implements PolygonSink {
        VertexConsumer vc;
        Matrix4f pm;
        Matrix3f nm;
        Vec3d cam;
        float r, g, b;
        int overlay, light;

        @Override
        public void polygon(int cell, int n, double[] p, double[] uv, double nx, double ny, double nz) {
            float shade = (float) ((ny > 0 ? ny * ny : 0.5 * ny * ny) + 0.6 * nx * nx + 0.8 * nz * nz);
            shade = 0.35f + 0.65f * shade;
            for (int i = 1; i + 1 < n; i++) {
                v(p, 0, shade, nx, ny, nz);
                v(p, i, shade, nx, ny, nz);
                v(p, i + 1, shade, nx, ny, nz);
                v(p, i + 1, shade, nx, ny, nz);
            }
        }

        private void v(double[] p, int i, float shade, double nx, double ny, double nz) {
            vc.vertex(pm, (float) (p[i * 3] - cam.x), (float) (p[i * 3 + 1] - cam.y), (float) (p[i * 3 + 2] - cam.z))
                .color(r * shade, g * shade, b * shade, 1f)
                .texture(0.5f, 0.5f)
                .overlay(overlay)
                .light(light)
                .normal(nm, (float) nx, (float) ny, (float) nz)
                .next();
        }
    }

    public static void render(WorldRenderContext ctx) {
        if (ClientHyper.entities.isEmpty() || ctx.consumers() == null) return;
        MatrixStack ms = ctx.matrixStack();
        Vec3d cam = ctx.camera().getPos();
        HypersliceConfig cfg = HypersliceConfig.get();
        VertexConsumer vc = ctx.consumers().getBuffer(RenderLayer.getEntitySolid(WHITE));
        DiffuseLighting.enableForLevel(ms.peek().getPositionMatrix());
        Sink sink = new Sink();
        sink.vc = vc;
        sink.pm = ms.peek().getPositionMatrix();
        sink.nm = ms.peek().getNormalMatrix();
        sink.cam = cam;
        sink.light = LightmapTextureManager.pack(0, 15);

        double radius = MinecraftClient.getInstance().options.getClampedViewDistance() * 16.0;
        double[] l = new double[4];
        double[] origin = new double[4];
        double[] axes = new double[16];
        long tick = ClientHyper.tickCount();
        for (ClientEntity ce : ClientHyper.entities.values()) {
            EntityDef def = ce.e.def;
            double[] pos = ce.lerp(tick, ctx.tickDelta());
            ClientHyper.frame.toLocal(pos[0], pos[1] + def.height * 0.5, pos[2], pos[3], l);
            if (Math.abs(l[3]) > 3.2) continue; // cannot reach the slice
            double dx = l[0] - cam.x, dy = l[1] - cam.y, dz = l[2] - cam.z;
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 > radius * radius) continue;
            sink.overlay = OverlayTexture.packUv(OverlayTexture.getU(0f), OverlayTexture.getV(ce.hurt > 0));
            double[] ax = ce.e.axes();
            boolean fullParts = cfg.entitySliceQuality >= 2 || (cfg.entitySliceQuality == 1 && d2 < 48 * 48);
            if (fullParts) {
                for (BodyPart part : def.parts) {
                    EntityGeometry.partBox(pos, ax, part, origin, axes);
                    int rgb = part.rgb();
                    sink.r = ((rgb >> 16) & 255) / 255f; sink.g = ((rgb >> 8) & 255) / 255f; sink.b = (rgb & 255) / 255f;
                    SLICER.slice(origin, axes, ClientHyper.frame, 0xFF, sink);
                }
            } else {
                BodyPart box = new BodyPart(0, def.height / 2, 0, def.width / 2, def.height / 2, def.width / 2, def.wThickness / 2,
                    def.parts.isEmpty() ? 0x808080 : def.parts.get(0).rgb());
                EntityGeometry.partBox(pos, ax, box, origin, axes);
                int rgb = box.rgb();
                sink.r = ((rgb >> 16) & 255) / 255f; sink.g = ((rgb >> 8) & 255) / 255f; sink.b = (rgb & 255) / 255f;
                SLICER.slice(origin, axes, ClientHyper.frame, 0xFF, sink);
            }
        }
    }
}
