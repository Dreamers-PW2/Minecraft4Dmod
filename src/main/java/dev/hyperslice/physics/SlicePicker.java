package dev.hyperslice.physics;

import dev.hyperslice.math.ParallelotopeSlicer;
import dev.hyperslice.math.PolygonSink;
import dev.hyperslice.math.SliceFrame;
import dev.hyperslice.world.BlockProps;
import dev.hyperslice.world.HyperBlocks;
import dev.hyperslice.world.HyperWorld;

import java.util.function.Predicate;

/**
 * Ray casting against the *actual sliced polygons* of 4D blocks and entity bodies, so that what you can hit is exactly
 * what is drawn. Rays live in slice space (the ordinary Minecraft coordinates); each candidate hypercube is sliced and
 * its polygons are intersected with the ray (Moller-Trumbore on the triangle fans).
 */
public final class SlicePicker {
    private static final ThreadLocal<ParallelotopeSlicer> SLICER = ThreadLocal.withInitial(ParallelotopeSlicer::new);

    private SlicePicker() {}

    public static final class Hit {
        public int bx, by, bz, bw;
        /** 0..7 = axis*2+side of the hit facet. The block across that facet is the placement target. */
        public int cell;
        public double dist;
        public double nx, ny, nz;
        public short block;
        public int entityId = -1;

        /** 4D block coordinates adjacent to the hit facet (where a placed block goes). */
        public int[] neighbour() {
            int[] p = {bx, by, bz, bw};
            p[cell >> 1] += (cell & 1) == 1 ? 1 : -1;
            return p;
        }
    }

    private static final class RaySink implements PolygonSink {
        double ox, oy, oz, dx, dy, dz, best;
        int bestCell = -1;
        double bnx, bny, bnz;

        @Override
        public void polygon(int cell, int n, double[] p, double[] uv, double nx, double ny, double nz) {
            for (int i = 1; i + 1 < n; i++) {
                double t = triangle(p, 0, i, i + 1);
                if (t > 1e-7 && t < best) { best = t; bestCell = cell; bnx = nx; bny = ny; bnz = nz; }
            }
        }

        private double triangle(double[] p, int a, int b, int c) {
            double e1x = p[b * 3] - p[a * 3], e1y = p[b * 3 + 1] - p[a * 3 + 1], e1z = p[b * 3 + 2] - p[a * 3 + 2];
            double e2x = p[c * 3] - p[a * 3], e2y = p[c * 3 + 1] - p[a * 3 + 1], e2z = p[c * 3 + 2] - p[a * 3 + 2];
            double px = dy * e2z - dz * e2y, py = dz * e2x - dx * e2z, pz = dx * e2y - dy * e2x;
            double det = e1x * px + e1y * py + e1z * pz;
            if (Math.abs(det) < 1e-14) return -1;
            double inv = 1 / det;
            double tx = ox - p[a * 3], ty = oy - p[a * 3 + 1], tz = oz - p[a * 3 + 2];
            double u = (tx * px + ty * py + tz * pz) * inv;
            if (u < -1e-9 || u > 1 + 1e-9) return -1;
            double qx = ty * e1z - tz * e1y, qy = tz * e1x - tx * e1z, qz = tx * e1y - ty * e1x;
            double v = (dx * qx + dy * qy + dz * qz) * inv;
            if (v < -1e-9 || u + v > 1 + 1e-9) return -1;
            return (e2x * qx + e2y * qy + e2z * qz) * inv;
        }
    }

    /** Casts a ray (direction need not be normalised) in slice space against all matching blocks. */
    public static Hit raycastBlocks(HyperWorld world, SliceFrame f, double ox, double oy, double oz,
                                    double dx, double dy, double dz, double reach, Predicate<BlockProps> filter) {
        double l = Math.sqrt(dx * dx + dy * dy + dz * dz);
        dx /= l; dy /= l; dz /= l;
        double ex = ox + dx * reach, ey = oy + dy * reach, ez = oz + dz * reach;
        Box3 region = new Box3(Math.min(ox, ex), Math.min(oy, ey), Math.min(oz, ez),
            Math.max(ox, ex), Math.max(oy, ey), Math.max(oz, ez)).expand(0.02);

        double[] mn = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
        double[] mx = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int i = 0; i < 8; i++) {
            var p = f.toWorld((i & 1) == 0 ? region.minX : region.maxX, (i & 2) == 0 ? region.minY : region.maxY,
                (i & 4) == 0 ? region.minZ : region.maxZ);
            for (int k = 0; k < 4; k++) { mn[k] = Math.min(mn[k], p.get(k)); mx[k] = Math.max(mx[k], p.get(k)); }
        }
        double halfL1 = 0;
        for (int k = 0; k < 4; k++) halfL1 += Math.abs(f.axis(3, k));
        halfL1 = 0.5 * halfL1 + 1e-6;

        ParallelotopeSlicer slicer = SLICER.get();
        RaySink sink = new RaySink();
        sink.ox = ox; sink.oy = oy; sink.oz = oz; sink.dx = dx; sink.dy = dy; sink.dz = dz;
        sink.best = reach;
        double[] origin = new double[4];
        double[] axes = new double[16];
        Hit hit = null;
        int x0 = (int) Math.floor(mn[0]) - 1, x1 = (int) Math.floor(mx[0]) + 1;
        int y0 = Math.max(0, (int) Math.floor(mn[1]) - 1), y1 = Math.min(HyperWorld.HEIGHT - 1, (int) Math.floor(mx[1]) + 1);
        int z0 = (int) Math.floor(mn[2]) - 1, z1 = (int) Math.floor(mx[2]) + 1;
        int w0 = (int) Math.floor(mn[3]) - 1, w1 = (int) Math.floor(mx[3]) + 1;
        for (int w = w0; w <= w1; w++)
            for (int y = y0; y <= y1; y++)
                for (int z = z0; z <= z1; z++)
                    for (int x = x0; x <= x1; x++) {
                        if (Math.abs(f.signedDistance(x + 0.5, y + 0.5, z + 0.5, w + 0.5)) > halfL1) continue;
                        short id = world.getBlock(x, y, z, w);
                        if (id == 0) continue;
                        BlockProps p = HyperBlocks.get(id);
                        if (!filter.test(p)) continue;
                        origin[0] = x + p.minX; origin[1] = y + p.minY; origin[2] = z + p.minZ; origin[3] = w;
                        java.util.Arrays.fill(axes, 0);
                        axes[0] = p.maxX - p.minX; axes[5] = p.maxY - p.minY; axes[10] = p.maxZ - p.minZ; axes[15] = 1;
                        double before = sink.best;
                        slicer.slice(origin, axes, f, 0xFF, sink);
                        if (sink.best < before) {
                            if (hit == null) hit = new Hit();
                            hit.bx = x; hit.by = y; hit.bz = z; hit.bw = w; hit.block = id;
                            hit.cell = sink.bestCell; hit.dist = sink.best;
                            hit.nx = sink.bnx; hit.ny = sink.bny; hit.nz = sink.bnz;
                        }
                    }
        return hit;
    }

    /** Distance along the ray to the sliced parallelotope, or a negative number if missed. */
    public static double raycastParallelotope(double[] origin4, double[] axes, SliceFrame f, double ox, double oy, double oz,
                                              double dx, double dy, double dz, double maxDist) {
        RaySink sink = new RaySink();
        double l = Math.sqrt(dx * dx + dy * dy + dz * dz);
        sink.ox = ox; sink.oy = oy; sink.oz = oz; sink.dx = dx / l; sink.dy = dy / l; sink.dz = dz / l;
        sink.best = maxDist;
        SLICER.get().slice(origin4, axes, f, 0xFF, sink);
        return sink.bestCell >= 0 ? sink.best : -1;
    }
}
