package dev.hyperslice.physics;

import java.util.List;

/**
 * Collision of slice-space boxes (the player's 3D body inside the slice) against the exact convex polytopes in which
 * 4D blocks cut the slice. Uses the separating-axis theorem; for a hypercube section the only candidate axes are
 * the 3 box axes, the 4 face normals, and the cross products of box axes with the 4 edge directions (19 axes),
 * so it is exact and cheap.
 *
 * Movement is resolved axis by axis (Y first, then the longer horizontal axis), like vanilla, with sub-stepped
 * sweeps so thin slivers cannot be tunnelled, plus vanilla-style step-up.
 */
public final class SliceCollision {
    public static final double EPS = 1e-6;
    private static final double SWEEP_STEP = 0.1;

    private SliceCollision() {}

    /** Penetration depth of the box into the section (0 if they are separated or merely touching). */
    public static double penetration(Box3 b, Section s, double[] dirOut) {
        double cx = b.centerX(), cy = b.centerY(), cz = b.centerZ();
        double hx = (b.maxX - b.minX) * 0.5, hy = (b.maxY - b.minY) * 0.5, hz = (b.maxZ - b.minZ) * 0.5;
        double best = Double.MAX_VALUE;
        double bdx = 0, bdy = 0, bdz = 0;
        for (int i = 0; i < 19; i++) {
            double ax, ay, az;
            if (i < 3) {
                ax = i == 0 ? 1 : 0; ay = i == 1 ? 1 : 0; az = i == 2 ? 1 : 0;
            } else if (i < 7) {
                int f = (i - 3) * 3;
                ax = s.faceN[f]; ay = s.faceN[f + 1]; az = s.faceN[f + 2];
            } else {
                int bi = (i - 7) / 4, ei = ((i - 7) % 4) * 3;
                double ex = s.edgeD[ei], ey = s.edgeD[ei + 1], ez = s.edgeD[ei + 2];
                // cross(box axis, edge)
                if (bi == 0) { ax = 0; ay = -ez; az = ey; }
                else if (bi == 1) { ax = ez; ay = 0; az = -ex; }
                else { ax = -ey; ay = ex; az = 0; }
                double l = Math.sqrt(ax * ax + ay * ay + az * az);
                if (l < 1e-9) continue;
                ax /= l; ay /= l; az /= l;
            }
            if (ax == 0 && ay == 0 && az == 0) continue;
            double bc = cx * ax + cy * ay + cz * az;
            double br = hx * Math.abs(ax) + hy * Math.abs(ay) + hz * Math.abs(az);
            double smin = Double.MAX_VALUE, smax = -Double.MAX_VALUE;
            for (int k = 0; k < s.n; k++) {
                double p = s.x[k] * ax + s.y[k] * ay + s.z[k] * az;
                if (p < smin) smin = p;
                if (p > smax) smax = p;
            }
            double lo = Math.max(bc - br, smin), hi = Math.min(bc + br, smax);
            double overlap = hi - lo;
            if (overlap <= EPS) return 0;
            if (overlap < best) {
                best = overlap;
                double sc = 0.5 * (smin + smax);
                double sg = bc >= sc ? 1 : -1;
                bdx = ax * sg; bdy = ay * sg; bdz = az * sg;
            }
        }
        if (dirOut != null) { dirOut[0] = bdx; dirOut[1] = bdy; dirOut[2] = bdz; }
        return best == Double.MAX_VALUE ? 0 : best;
    }

    public static boolean overlaps(Box3 b, Section s) {
        return s.aabbIntersects(b) && penetration(b, s, null) > 0;
    }

    public static boolean blocked(Box3 b, List<Section> secs) {
        for (Section s : secs) if (overlaps(b, s)) return true;
        return false;
    }

    /** Largest |displacement| <= |dist| along {@code axis} (same sign) before the box hits a section. */
    public static double sweep(Box3 box, int axis, double dist, List<Section> secs) {
        if (dist == 0 || secs.isEmpty()) return dist;
        int steps = Math.max(1, (int) Math.ceil(Math.abs(dist) / SWEEP_STEP));
        double lastFree = 0;
        for (int i = 1; i <= steps; i++) {
            double d = dist * i / steps;
            if (blocked(box.offsetAxis(axis, d), secs)) {
                double lo = lastFree, hi = d;
                for (int it = 0; it < 16; it++) {
                    double mid = 0.5 * (lo + hi);
                    if (blocked(box.offsetAxis(axis, mid), secs)) hi = mid; else lo = mid;
                }
                return lo;
            }
            lastFree = d;
        }
        return dist;
    }

    /** Result {dx, dy, dz} of moving the box by (mx,my,mz) with collisions and step-up. */
    public static double[] collide(Box3 box, double mx, double my, double mz, List<Section> secs,
                                   double stepHeight, boolean onGround) {
        double[] r = slide(box, mx, my, mz, secs);
        boolean horizBlocked = r[0] != mx || r[2] != mz;
        boolean grounded = onGround || (r[1] != my && my < 0);
        if (stepHeight > 0 && grounded && horizBlocked) {
            double up = sweep(box, 1, stepHeight, secs);
            if (up > 1e-5) {
                Box3 raised = box.offset(0, up, 0);
                double[] h = slide(raised, mx, 0, mz, secs);
                Box3 moved = raised.offset(h[0], 0, h[2]);
                double down = sweep(moved, 1, -up + Math.min(0, my), secs);
                double sy = up + down;
                if (h[0] * h[0] + h[2] * h[2] > r[0] * r[0] + r[2] * r[2] + 1e-9 && sy >= -1e-9) {
                    return new double[] {h[0], sy, h[2]};
                }
            }
        }
        return r;
    }

    private static double[] slide(Box3 box, double mx, double my, double mz, List<Section> secs) {
        double dy = sweep(box, 1, my, secs);
        Box3 b = box.offset(0, dy, 0);
        double dx, dz;
        if (Math.abs(mx) >= Math.abs(mz)) {
            dx = sweep(b, 0, mx, secs);
            b = b.offset(dx, 0, 0);
            dz = sweep(b, 2, mz, secs);
        } else {
            dz = sweep(b, 2, mz, secs);
            b = b.offset(0, 0, dz);
            dx = sweep(b, 0, mx, secs);
        }
        return new double[] {dx, dy, dz};
    }

    /** Offset that pushes a penetrating box out of all sections (iterative MTV); zero if free. */
    public static double[] depenetrate(Box3 box, List<Section> secs, double maxPush) {
        double[] total = new double[3];
        double[] dir = new double[3];
        Box3 b = box;
        for (int iter = 0; iter < 8; iter++) {
            boolean any = false;
            for (Section s : secs) {
                if (!s.aabbIntersects(b)) continue;
                double depth = penetration(b, s, dir);
                if (depth <= EPS) continue;
                double push = Math.min(depth + 1e-4, maxPush);
                total[0] += dir[0] * push; total[1] += dir[1] * push; total[2] += dir[2] * push;
                b = b.offset(dir[0] * push, dir[1] * push, dir[2] * push);
                any = true;
            }
            if (!any) break;
        }
        return total;
    }
}
