package dev.hyperslice.client.ui;

import dev.hyperslice.HypersliceConfig;
import dev.hyperslice.client.ClientEntity;
import dev.hyperslice.client.ClientHyper;
import dev.hyperslice.math.RotationPlane;
import dev.hyperslice.math.SliceFrame;
import dev.hyperslice.math.Vec4;
import dev.hyperslice.physics.SlicePicker;
import dev.hyperslice.world.HyperBlocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** Optional on-screen diagnostics for the 4D systems (toggle with the debug key). */
public final class DebugHud {
    private DebugHud() {}

    public static void render(DrawContext ctx, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!ClientHyper.active || mc.player == null || mc.options.hudHidden) return;
        ClientPlayerEntity p = mc.player;
        SliceFrame f = ClientHyper.frame;
        HypersliceConfig cfg = HypersliceConfig.get();
        Vec4 pos = f.toWorld(p.getX(), p.getY(), p.getZ());

        // compact always-on indicator
        String small = String.format("4D  W %.2f   %s%s", pos.w(), ClientHyper.plane, ClientHyper.smoother.isAnimating() ? "  rotating" : "");
        ctx.drawTextWithShadow(mc.textRenderer, Text.literal(small), 4, 4, 0xFFB0E0FF);
        if (!cfg.debugHud) return;

        List<String> l = new ArrayList<>();
        l.add("\u00a7bHyperslice 4D debug");
        l.add(String.format("4D position  X %.2f  Y %.2f  Z %.2f  W %.2f", pos.x(), pos.y(), pos.z(), pos.w()));
        Vec4 n = f.normal();
        l.add(String.format("slice normal  (%.3f, %.3f, %.3f, %.3f)   tilt from XYZ: %.1f\u00b0", n.x(), n.y(), n.z(), n.w(), Math.toDegrees(f.tiltAngle())));
        for (int i = 0; i < 3; i++) {
            Vec4 a = f.axisVec(i);
            l.add(String.format("slice %s  (%.3f, %.3f, %.3f, %.3f)", new String[] {"right  ", "up     ", "forward"}[i], a.x(), a.y(), a.z(), a.w()));
        }
        StringBuilder pend = new StringBuilder();
        for (RotationPlane rp : RotationPlane.values()) {
            double v = ClientHyper.smoother.pending(rp);
            if (Math.abs(v) > 1e-4) pend.append(String.format(" %s %+.1f\u00b0", rp, Math.toDegrees(v)));
        }
        l.add("rotation plane " + ClientHyper.plane + "   pending:" + (pend.length() == 0 ? " none" : pend));
        var m = ClientHyper.mesher;
        if (m != null) {
            l.add(String.format("slice mesh  chunks %d  vertices %d  last generation %.0f ms  jobs pending %d  generations %d",
                m.lastChunkCount, m.totalVertices(), m.lastGenerationMs, m.pendingJobs(), m.generationsCompleted));
        }
        if (ClientHyper.world != null) {
            l.add(String.format("4D world  seed %d  loaded 4D chunks %d", ClientHyper.world.seed(), ClientHyper.world.loadedCount()));
        }
        int near = 0;
        double[] ln = new double[4];
        for (ClientEntity ce : ClientHyper.entities.values()) {
            f.toLocal(ce.cur[0], ce.cur[1] + ce.e.def.height / 2, ce.cur[2], ce.cur[3], ln);
            if (Math.abs(ln[3]) < ce.e.def.wThickness / 2 + 1.0) near++;
        }
        l.add(String.format("4D entities known %d, within slice reach %d", ClientHyper.entities.size(), near));
        SlicePicker.Hit h = ClientHyper.blockHit;
        if (h != null) {
            String[] axis = {"X", "Y", "Z", "W"};
            l.add(String.format("target %s @ (%d, %d, %d, %d)  facet %s%s  dist %.2f",
                HyperBlocks.nameOf(h.block), h.bx, h.by, h.bz, h.bw, (h.cell & 1) == 1 ? "+" : "-", axis[h.cell >> 1], h.dist));
            l.add("  hit facet normal in slice: " + String.format("(%.2f, %.2f, %.2f)", h.nx, h.ny, h.nz)
                + (h.cell >> 1 == 3 ? "  [a W facet: only visible because the slice is tilted]" : ""));
        } else if (ClientHyper.entityHit != null) {
            l.add("target entity " + ClientHyper.entityHit.e.def.kind);
        }
        int y = 16;
        for (String s : l) {
            ctx.drawTextWithShadow(mc.textRenderer, Text.literal(s), 4, y, 0xFFFFFFFF);
            y += 10;
        }
        drawTesseract(ctx, mc, ctx.getScaledWindowWidth() - 70, 70, 52, pos);
    }

    /**
     * Wireframe of the unit tesseract around the player in slice-local coordinates: edges on the +normal side of the
     * slice are drawn cyan, on the -normal side orange, so the orientation of the hyperplane against the 4D axes is visible.
     */
    private static void drawTesseract(DrawContext ctx, MinecraftClient mc, int cx, int cy, int size, Vec4 pos) {
        SliceFrame f = ClientHyper.frame;
        double bx = Math.floor(pos.x()), by = Math.floor(pos.y()), bz = Math.floor(pos.z()), bw = Math.floor(pos.w());
        double[][] pts = new double[16][2];
        double[] side = new double[16];
        double[] l = new double[4];
        for (int v = 0; v < 16; v++) {
            f.toLocal(bx + (v & 1), by + ((v >> 1) & 1), bz + ((v >> 2) & 1), bw + ((v >> 3) & 1), l);
            double dx = l[0] - (pos.x() - bx - 0.5 + 0.5 - 0.5) * 0; // keep local coordinates relative to the block centre below
            double px = l[0] - mc.player.getX(), py = l[1] - mc.player.getY() - 0.9, pz = l[2] - mc.player.getZ();
            double depth = 1.0 / (1.0 - 0.18 * l[3]);
            double ax = px * depth, ay = py * depth, az = pz * depth;
            pts[v][0] = cx + (ax + 0.5 * az) * size * 0.45;
            pts[v][1] = cy - (ay + 0.35 * az) * size * 0.45;
            side[v] = l[3];
        }
        for (int i = 0; i < 4; i++)
            for (int v = 0; v < 16; v++) {
                if (((v >> i) & 1) != 0) continue;
                int u = v | (1 << i);
                boolean crossing = (side[v] > 0) != (side[u] > 0);
                int color = crossing ? 0xFFFFFF55 : (side[v] + side[u]) > 0 ? 0xFF55DDFF : 0xFFFF9944;
                for (int s = 0; s <= 24; s++) {
                    double t = s / 24.0;
                    int x = (int) (pts[v][0] + (pts[u][0] - pts[v][0]) * t), y = (int) (pts[v][1] + (pts[u][1] - pts[v][1]) * t);
                    ctx.fill(x, y, x + 1, y + 1, color);
                }
            }
        ctx.drawTextWithShadow(mc.textRenderer, Text.literal("tesseract / slice"), cx - 40, cy + size, 0xFFCCCCCC);
    }
}
